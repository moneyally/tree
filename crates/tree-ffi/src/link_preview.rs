//! Link previews made by the sender's device (`tree_client::link_preview`).
//! Only type conversions.

use super::*;
use tree_client::payload::{BlobRef, LinkPreview, PreviewImage};

/// A preview's picture: an encrypted blob reference (JSON, opaque to apps), its size and type.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct PreviewPicture {
    pub blob: String,
    pub width: u32,
    pub height: u32,
    pub mime: String,
}

/// What the sender's device found on a page (shown above the input).
#[derive(Debug, Clone, uniffi::Record)]
pub struct FetchedLinkInfo {
    pub url: String,
    pub title: String,
    pub description: Option<String>,
    pub site: Option<String>,
    /// The page's picture as fetched; the app scales it down before attaching it.
    pub image: Option<Vec<u8>>,
    pub image_mime: Option<String>,
}

impl From<PreviewImage> for PreviewPicture {
    fn from(i: PreviewImage) -> Self {
        PreviewPicture { blob: serde_json::to_string(&i.r).expect("JSON"), width: i.w, height: i.h, mime: i.mime }
    }
}

impl TryFrom<PreviewPicture> for PreviewImage {
    type Error = TreeError;
    fn try_from(p: PreviewPicture) -> R<Self> {
        let r: BlobRef = serde_json::from_str(&p.blob).map_err(|e| TreeError::Usage { reason: format!("picture reference: {e}") })?;
        Ok(PreviewImage { r, w: p.width, h: p.height, mime: p.mime })
    }
}

impl From<LinkPreview> for Preview {
    fn from(p: LinkPreview) -> Self {
        Preview { url: p.url, title: p.title, description: p.description, site: p.site, image: p.img.map(Into::into), above: p.above, small: p.small }
    }
}

impl TryFrom<Preview> for LinkPreview {
    type Error = TreeError;
    fn try_from(p: Preview) -> R<Self> {
        Ok(LinkPreview { url: p.url, title: p.title, description: p.description, site: p.site, img: p.image.map(TryInto::try_into).transpose()?, above: p.above, small: p.small })
    }
}

/// The first web link of a text (the one the reference previews).
#[uniffi::export]
pub fn first_link(text: String) -> Option<String> {
    tree_client::link_preview::first_link(&text)
}

#[uniffi::export]
impl TreeSession {
    /// Fetches the page of `url` on this device (never through the Tree
    /// server); none while `user.link_preview` is released or the page has nothing.
    pub fn fetch_link_preview(&self, url: String) -> R<Option<FetchedLinkInfo>> {
        Ok(self.s().fetch_link_preview(&url)?.map(|f| {
            let (image, image_mime) = f.image.map(|(b, m)| (Some(b), Some(m))).unwrap_or((None, None));
            FetchedLinkInfo { url: f.url, title: f.title, description: f.description, site: f.site, image, image_mime }
        }))
    }

    /// Uploads a preview's picture (already scaled, without metadata) as an encrypted blob.
    pub fn attach_preview_image(&self, bytes: Vec<u8>, mime: String, width: u32, height: u32) -> R<PreviewPicture> {
        Ok(self.s().attach_preview_image(&bytes, &mime, width, height)?.into())
    }

    /// A received preview's picture, from the Tree server (checked).
    pub fn preview_image(&self, image: PreviewPicture) -> R<Vec<u8>> {
        Ok(self.s().preview_image(&image.try_into()?)?.to_vec())
    }

    /// A text with its link preview (and the rich editor's entities, a reply, a quote...).
    #[allow(clippy::too_many_arguments)]
    pub fn send_with_preview(
        &self,
        group: String,
        text: String,
        entities: Vec<TextEntity>,
        formatted: bool,
        mentions: Vec<String>,
        all: bool,
        silent: bool,
        reply_to: Option<String>,
        quote: Option<String>,
        ext_reply: Option<ExtReplyInfo>,
        preview: Option<Preview>,
    ) -> R<String> {
        let o = TextOptions {
            ext_reply: ext_reply.map(|x| tree_client::payload::ExtReply { name: x.name, text: x.text, chat: x.chat }),
            entities: entities.into_iter().map(Into::into).collect(),
            formatted,
            mentions: mentions.iter().map(|m| member(m)).collect::<R<_>>()?,
            all,
            silent,
            reply_to,
            quote,
            preview: preview.map(TryInto::try_into).transpose()?,
            ..Default::default()
        };
        Ok(self.s().send_text_with(&unhex(&group, "group")?, &text, &o)?)
    }
}
