//! Link previews made by the sender's device (wave A2; reference
//! ChatActivity.searchLinks / showFieldPanelForWebPage 15991-16033 and the
//! "Link" tab of MessagePreviewView 1110-1205).
//!
//! The reference has its servers fetch the page. Secretgram never tells its
//! server the links people send: the **sender's** device fetches the page
//! directly (only while `user.link_preview` is applied), reads its OpenGraph
//! tags (title, description, site name, picture), uploads the picture as an
//! encrypted blob (PROTOCOL.md 6.12) and puts the preview inside the end-to-end
//! encrypted text (`Payload::Text.preview`). Receivers show it and download
//! the picture from the Tree server like any attachment; they never contact
//! the site. What the site learns: the sender's address and that this link
//! was previewed (as when the sender opens it in a browser). What the Tree
//! server learns: an encrypted blob of a certain size was uploaded.
//!
//! Limits: the first [`MAX_PAGE_BYTES`] of the page, a picture of at most
//! [`MAX_IMAGE_BYTES`], [`TIMEOUT`] per request, [`MAX_REDIRECTS`]
//! redirects, http(s) only, no cookies.

use std::io::Read;
use std::time::Duration;

use zeroize::Zeroizing;

use crate::payload::{LinkPreview, PreviewImage};
use crate::{Error, Session, StoredMessage};

/// The part of a page read for its tags.
pub const MAX_PAGE_BYTES: usize = 1024 * 1024;
/// Largest preview picture fetched and sent.
pub const MAX_IMAGE_BYTES: usize = 5 * 1024 * 1024;
pub const TIMEOUT: Duration = Duration::from_secs(10);
pub const MAX_REDIRECTS: usize = 5;
const UA: &str = "Mozilla/5.0 (compatible; SecretgramLinkPreview/1.0)";

/// What the sender's device found on a page: shown above the input, then
/// sent with the message (`Session::attach_preview_image` for the picture).
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct FetchedLink {
    /// The link as written in the text.
    pub url: String,
    pub title: String,
    pub description: Option<String>,
    pub site: Option<String>,
    /// The picture's bytes and type (`image/jpeg`, `image/png`, `image/webp`).
    pub image: Option<(Vec<u8>, String)>,
}

/// The tags of a page (`og:*`, `twitter:*`, `<title>`, `description`).
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct PageMeta {
    pub title: Option<String>,
    pub description: Option<String>,
    pub site: Option<String>,
    pub image: Option<String>,
}

/// The first web link in a text, as the reference previews the first link
/// (`http://`, `https://`, or `www.` taken as https). Trailing punctuation is
/// not part of it.
pub fn first_link(text: &str) -> Option<String> {
    for word in text.split(|c: char| c.is_whitespace() || matches!(c, '<' | '>' | '"' | '\'')) {
        let lower = word.to_ascii_lowercase();
        let start = ["https://", "http://", "www."].iter().filter_map(|p| lower.find(p)).min();
        let Some(start) = start else { continue };
        let mut w = &word[start..];
        while let Some(c) = w.chars().last() {
            // A closing bracket stays only while it closes one opened inside the link.
            let unbalanced = c == ')' && w.matches(')').count() > w.matches('(').count();
            if matches!(c, '.' | ',' | ';' | ':' | '!' | '?' | ']' | '}') || unbalanced {
                w = &w[..w.len() - c.len_utf8()];
            } else {
                break;
            }
        }
        let url = if w.to_ascii_lowercase().starts_with("www.") { format!("https://{w}") } else { w.to_string() };
        if let Ok(u) = reqwest::Url::parse(&url) {
            if matches!(u.scheme(), "http" | "https") && u.host_str().is_some_and(|h| h.contains('.')) {
                return Some(url);
            }
        }
    }
    None
}

/// Reads the preview tags of an HTML page. Relative picture links are made
/// absolute against `base`; only http(s) pictures are kept.
pub fn parse_page(html: &str, base: &reqwest::Url) -> PageMeta {
    let mut m = PageMeta::default();
    let (mut og_title, mut tw_title, mut og_desc, mut tw_desc, mut desc, mut og_img, mut tw_img) = (None, None, None, None, None, None, None);
    let lower = html.to_ascii_lowercase();
    let mut at = 0;
    while let Some(i) = lower[at..].find("<meta") {
        let s = at + i;
        let Some(e) = lower[s..].find('>') else { break };
        let tag = &html[s + 5..s + e];
        at = s + e;
        let attrs = attributes(tag);
        let get = |k: &str| attrs.iter().find(|(n, _)| n == k).map(|(_, v)| v.clone());
        let key = get("property").or_else(|| get("name")).unwrap_or_default().to_ascii_lowercase();
        let Some(content) = get("content").map(|c| clean(&c)).filter(|c| !c.is_empty()) else { continue };
        match key.as_str() {
            "og:title" => og_title.get_or_insert(content),
            "twitter:title" => tw_title.get_or_insert(content),
            "og:description" => og_desc.get_or_insert(content),
            "twitter:description" => tw_desc.get_or_insert(content),
            "description" => desc.get_or_insert(content),
            "og:site_name" => m.site.get_or_insert(content),
            "og:image" | "og:image:url" | "og:image:secure_url" => og_img.get_or_insert(content),
            "twitter:image" | "twitter:image:src" => tw_img.get_or_insert(content),
            _ => continue,
        };
    }
    let title_tag = lower.find("<title").and_then(|s| {
        let open = s + lower[s..].find('>')? + 1;
        let close = open + lower[open..].find("</title")?;
        Some(clean(&html[open..close])).filter(|t| !t.is_empty())
    });
    m.title = og_title.or(tw_title).or(title_tag);
    m.description = og_desc.or(tw_desc).or(desc);
    m.image = og_img.or(tw_img).and_then(|i| base.join(&i).ok()).filter(|u| matches!(u.scheme(), "http" | "https")).map(|u| u.to_string());
    m
}

/// `name="value"` pairs of a tag (quoted with " or ', or bare).
fn attributes(tag: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let b = tag.as_bytes();
    let mut i = 0;
    while i < b.len() {
        while i < b.len() && (b[i].is_ascii_whitespace() || b[i] == b'/') {
            i += 1;
        }
        let ns = i;
        while i < b.len() && !b[i].is_ascii_whitespace() && b[i] != b'=' && b[i] != b'/' {
            i += 1;
        }
        let name = tag[ns..i].to_ascii_lowercase();
        while i < b.len() && b[i].is_ascii_whitespace() {
            i += 1;
        }
        if i < b.len() && b[i] == b'=' {
            i += 1;
            while i < b.len() && b[i].is_ascii_whitespace() {
                i += 1;
            }
            let value = if i < b.len() && (b[i] == b'"' || b[i] == b'\'') {
                let q = b[i];
                let vs = i + 1;
                let ve = tag[vs..].bytes().position(|c| c == q).map_or(tag.len(), |p| vs + p);
                i = (ve + 1).min(b.len());
                &tag[vs..ve]
            } else {
                let vs = i;
                while i < b.len() && !b[i].is_ascii_whitespace() {
                    i += 1;
                }
                &tag[vs..i]
            };
            if !name.is_empty() {
                out.push((name, value.to_string()));
            }
        } else if !name.is_empty() {
            out.push((name, String::new()));
        } else {
            i += 1;
        }
    }
    out
}

/// HTML entities decoded, white space collapsed.
fn clean(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    let mut rest = s;
    while let Some(i) = rest.find('&') {
        out.push_str(&rest[..i]);
        rest = &rest[i..];
        let end = rest[..rest.len().min(12)].find(';');
        let decoded = end.and_then(|e| {
            let ent = &rest[1..e];
            let c = match ent {
                "amp" => Some('&'),
                "lt" => Some('<'),
                "gt" => Some('>'),
                "quot" => Some('"'),
                "apos" | "#39" => Some('\''),
                "nbsp" => Some(' '),
                _ if ent.starts_with("#x") || ent.starts_with("#X") => u32::from_str_radix(&ent[2..], 16).ok().and_then(char::from_u32),
                _ if ent.starts_with('#') => ent[1..].parse().ok().and_then(char::from_u32),
                _ => None,
            };
            c.map(|c| (c, e))
        });
        match decoded {
            Some((c, e)) => {
                out.push(c);
                rest = &rest[e + 1..];
            }
            None => {
                out.push('&');
                rest = &rest[1..];
            }
        }
    }
    out.push_str(rest);
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn cut(s: String, max: usize) -> String {
    if s.chars().count() <= max {
        s
    } else {
        let mut t: String = s.chars().take(max - 1).collect();
        t.push('…');
        t
    }
}

fn image_type(bytes: &[u8], declared: &str) -> Option<&'static str> {
    // By the bytes, not only the header: a page cannot make us send something else as a picture.
    if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        Some("image/jpeg")
    } else if bytes.starts_with(b"\x89PNG\r\n\x1a\n") {
        Some("image/png")
    } else if bytes.len() > 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        Some("image/webp")
    } else {
        let _ = declared;
        None
    }
}

fn read_limited(r: reqwest::blocking::Response, max: usize) -> Result<Vec<u8>, Error> {
    let mut buf = Vec::new();
    r.take(max as u64 + 1).read_to_end(&mut buf).map_err(|e| Error::Protocol(format!("reading the page: {e}")))?;
    Ok(buf)
}

fn http() -> Result<reqwest::blocking::Client, Error> {
    reqwest::blocking::Client::builder()
        .timeout(TIMEOUT)
        .redirect(reqwest::redirect::Policy::limited(MAX_REDIRECTS))
        .user_agent(UA)
        .build()
        .map_err(|e| Error::Protocol(e.to_string()))
}

/// Fetches `url` and makes its preview: what [`Session::fetch_link_preview`]
/// does once the setting allows it (separate for tests with a local page).
pub fn fetch(url: &str) -> Result<Option<FetchedLink>, Error> {
    let u = reqwest::Url::parse(url).map_err(|e| Error::Usage(format!("not a link: {e}")))?;
    if !matches!(u.scheme(), "http" | "https") {
        return Err(Error::Usage("only web links have previews".into()));
    }
    let c = http()?;
    let r = c.get(u.clone()).header("Accept", "text/html,application/xhtml+xml").send().map_err(|e| Error::Network(e.to_string()))?;
    if !r.status().is_success() {
        return Ok(None);
    }
    let final_url = r.url().clone();
    let ctype = r.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or("").to_ascii_lowercase();
    // A link straight to a picture: the picture is the preview.
    if ctype.starts_with("image/") {
        let bytes = read_limited(r, MAX_IMAGE_BYTES)?;
        if bytes.len() > MAX_IMAGE_BYTES {
            return Ok(None);
        }
        let Some(mime) = image_type(&bytes, &ctype) else { return Ok(None) };
        let name = final_url.path_segments().and_then(|mut s| s.next_back()).filter(|s| !s.is_empty()).unwrap_or("").to_string();
        return Ok(Some(FetchedLink { url: url.into(), title: cut(name, 200), description: None, site: final_url.host_str().map(str::to_string), image: Some((bytes, mime.into())) }));
    }
    if !(ctype.starts_with("text/html") || ctype.starts_with("application/xhtml") || ctype.is_empty()) {
        return Ok(None);
    }
    let mut page = read_limited(r, MAX_PAGE_BYTES)?;
    page.truncate(MAX_PAGE_BYTES);
    let html = String::from_utf8_lossy(&page);
    let meta = parse_page(&html, &final_url);
    let Some(title) = meta.title.clone().or_else(|| meta.site.clone()) else { return Ok(None) };
    let image = meta.image.as_deref().and_then(|iu| {
        let r = c.get(iu).header("Accept", "image/webp,image/png,image/jpeg").send().ok()?;
        if !r.status().is_success() {
            return None;
        }
        let ct = r.headers().get("content-type").and_then(|v| v.to_str().ok()).unwrap_or("").to_string();
        let bytes = read_limited(r, MAX_IMAGE_BYTES).ok()?;
        if bytes.len() > MAX_IMAGE_BYTES {
            return None;
        }
        image_type(&bytes, &ct).map(|m| (bytes, m.to_string()))
    });
    Ok(Some(FetchedLink {
        url: url.into(),
        title: cut(title, 200),
        description: meta.description.map(|d| cut(d, 500)),
        site: meta.site.map(|s| cut(s, 128)),
        image,
    }))
}

impl Session {
    /// The sender's device fetches the page of `url` for its preview. None
    /// while `user.link_preview` is released (nothing is fetched), or when
    /// the page has nothing to show.
    pub fn fetch_link_preview(&self, url: &str) -> Result<Option<FetchedLink>, Error> {
        if !self.is_applied("user.link_preview")? {
            return Ok(None);
        }
        fetch(url)
    }

    /// Uploads the preview's picture (the app has already scaled it down
    /// and dropped its metadata) as an encrypted blob for the message.
    pub fn attach_preview_image(&self, bytes: &[u8], mime: &str, w: u32, h: u32) -> Result<PreviewImage, Error> {
        if bytes.len() > MAX_IMAGE_BYTES {
            return Err(Error::Usage("preview picture too large".into()));
        }
        let mime = image_type(bytes, mime).ok_or_else(|| Error::Usage("a preview picture is a JPEG, PNG or WebP".into()))?;
        if !(1..=10_000).contains(&w) || !(1..=10_000).contains(&h) {
            return Err(Error::Usage("picture size".into()));
        }
        Ok(PreviewImage { r: self.upload_blob(bytes)?, w, h, mime: mime.into() })
    }

    /// The picture of a received preview (checked against its hashes and
    /// type); downloaded from the Tree server, never from the site.
    pub fn preview_image(&self, img: &PreviewImage) -> Result<Zeroizing<Vec<u8>>, Error> {
        let b = self.download_blob(&img.r, MAX_IMAGE_BYTES as u64)?;
        if image_type(&b, &img.mime) != Some(img.mime.as_str()) {
            return Err(Error::Protocol("preview picture is not what it says".into()));
        }
        Ok(b)
    }
}

/// A stored text's preview (kept in its data by `messages::text_data_in`).
pub fn stored_preview(m: &StoredMessage) -> Option<LinkPreview> {
    if m.kind != "text" {
        return None;
    }
    let v: serde_json::Value = serde_json::from_slice(m.data.as_deref()?).ok()?;
    serde_json::from_value::<LinkPreview>(v.get("preview")?.clone()).ok().filter(LinkPreview::is_valid)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn finds_the_first_link() {
        assert_eq!(first_link("see https://example.org/a?b=1, ok"), Some("https://example.org/a?b=1".into()));
        assert_eq!(first_link("www.example.com."), Some("https://www.example.com".into()));
        assert_eq!(first_link("(https://en.wikipedia.org/wiki/Tree_(data_structure))"), Some("https://en.wikipedia.org/wiki/Tree_(data_structure)".into()));
        assert_eq!(first_link("no link here"), None);
        assert_eq!(first_link("ftp://example.org file:///etc/passwd"), None);
        assert_eq!(first_link("https://localhost"), None);
    }

    #[test]
    fn reads_open_graph_tags() {
        let base = reqwest::Url::parse("https://news.example/story/1").unwrap();
        let html = r#"<html><head><title>Fallback &amp; title</title>
            <meta property="og:title" content="Big &quot;news&quot; today">
            <meta name='description' content='plain description'>
            <meta content="The story in short" property="og:description" />
            <meta property=og:site_name content=Example>
            <meta property="og:image" content="/img/a.jpg"></head></html>"#;
        let m = parse_page(html, &base);
        assert_eq!(m.title.as_deref(), Some("Big \"news\" today"));
        assert_eq!(m.description.as_deref(), Some("The story in short"));
        assert_eq!(m.site.as_deref(), Some("Example"));
        assert_eq!(m.image.as_deref(), Some("https://news.example/img/a.jpg"));
        let plain = parse_page("<title>\n  Just a\n title </title><meta name=description content=\"d &#x41;&#66;\">", &base);
        assert_eq!(plain.title.as_deref(), Some("Just a title"));
        assert_eq!(plain.description.as_deref(), Some("d AB"));
        assert_eq!(parse_page(r#"<meta property="og:image" content="javascript:alert(1)">"#, &base).image, None);
    }

    #[test]
    fn pictures_by_their_bytes() {
        assert_eq!(image_type(&[0xFF, 0xD8, 0xFF, 0xE0], "text/html"), Some("image/jpeg"));
        assert_eq!(image_type(b"<svg></svg>", "image/svg+xml"), None);
        assert_eq!(cut("abcdef".into(), 4), "abc…");
    }
}
