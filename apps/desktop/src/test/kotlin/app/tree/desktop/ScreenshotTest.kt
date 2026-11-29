package app.tree.desktop

import app.tree.shared.*

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import app.tree.ui.Route
import app.tree.ui.Tab
import app.tree.ui.TreeNav
import app.tree.ui.TreePlatform
import app.tree.ui.TreeUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the real screens, on a real local server, off-screen into PNG
 * files (no display needed): phone size and computer size, dark and light.
 */
class ScreenshotTest {
    private val url = System.getenv("TREE_URL")!!
    private val out = File(System.getenv("TREE_SHOTS") ?: "build/screenshots").apply { mkdirs() }

    /** The computer's platform shown in the phone layout. */
    private class Phone(d: DesktopPlatform, override val profilePath: String) : TreePlatform by d {
        override val isPhone = true
    }

    /** Phone 412 × 900 dp; `small`: 360 × 640 dp (a small phone); computer 1180 × 760. */
    private fun shot(name: String, model: AppModel, platform: TreePlatform, nav: TreeNav, dark: Boolean, phone: Boolean = true, small: Boolean = false) {
        val (w, h, d) = if (small) Triple(360 * 2, 640 * 2, 2f) else if (phone) Triple(412 * 2, 900 * 2, 2f) else Triple(1180, 760, 1f)
        ImageComposeScene(width = w, height = h, density = Density(d)) { TreeUi(model, platform, nav, dark) }.use { scene ->
            scene.render(0)
            // Pictures decode off the main thread; give them a moment, then draw again.
            Thread.sleep(400)
            scene.render(500_000_000L)
            Thread.sleep(200)
            val img = scene.render(1_000_000_000L)
            val png = img.encodeToData(EncodedImageFormat.PNG)!!.bytes
            File(out, "$name.png").writeBytes(png)
            assertTrue(png.size > 1000, name)
        }
    }

    @Test
    fun screens() = runBlocking {
        Strings.lang = Lang.KO
        val dir = Files.createTempDirectory("tree-shots").toString()
        val scope = CoroutineScope(Dispatchers.IO)
        // Screen settings (Looks) go to a file beside this test's profiles, not the real one.
        fun phone(m: AppModel) = Phone(DesktopPlatform(m, scope), "$dir/phone.db")

        val fresh = AppModel(this, Dispatchers.IO)
        shot("01-welcome", fresh, phone(fresh), TreeNav(), dark = true)

        val alice = AppModel(this, Dispatchers.IO)
        val bob = AppModel(this, Dispatchers.IO)
        val carol = AppModel(this, Dispatchers.IO)
        alice.createAccount("$dir/a.db", "pw", "정원", url, 8u)
        bob.createAccount("$dir/b.db", "pw", "민준", url, 8u)
        carol.createAccount("$dir/c.db", "pw", "서연", url, 8u)

        // A 1:1 chat.
        val dm = alice.newChat()!!
        alice.invite(dm, bob.state.value.account)
        bob.syncNow(); bob.accept(dm); alice.syncNow()
        alice.send(dm, "내일 몇 시에 볼까?")
        bob.syncNow()
        bob.send(dm, "3시 어때? 역 앞 카페에서 👍")

        // Carol is a contact too (only contacts may add someone to a group, user.group_add).
        val dc = alice.newChat()!!
        alice.invite(dc, carol.state.value.account)
        carol.syncNow(); carol.accept(dc); alice.syncNow()
        carol.send(dc, "사진 보내줄게요")

        // A group of three.
        val g = alice.newChat()!!
        alice.renameGroup(g, "주말 등산 모임 🌲")
        alice.invite(g, bob.state.value.account)
        alice.invite(g, carol.state.value.account)
        bob.syncNow(); bob.accept(g)
        carol.syncNow(); carol.accept(g)
        alice.syncNow()
        alice.send(g, "이번 주 토요일 북한산 어때요?")
        bob.syncNow(); carol.syncNow()
        bob.send(g, "좋아요! 몇 시 출발이에요?")
        bob.send(g, "저는 9시 전엔 힘들어요")
        carol.syncNow()
        carol.send(g, "🔥🔥")
        carol.send(g, "저도 갈게요. **김밥** 싸 갈게요 @정원 _참치로요_", formatted = true)
        alice.syncNow()
        alice.openChat(g)
        val first = alice.state.value.messages.first { it.text?.startsWith("이번 주") == true }
        alice.pinMessage(g, first.id, null)
        bob.syncNow()
        bob.openChat(g)
        val bobsQuestion = bob.state.value.messages.first { it.text?.startsWith("좋아요") == true }
        bob.react(g, first.id, "👍")
        carol.syncNow(); carol.react(g, first.id, "👍")
        alice.syncNow()
        alice.reply(g, "10시에 구파발역 2번 출구에서 만나요", bobsQuestion.id)
        val carolsLine = alice.state.value.messages.first { it.text?.startsWith("저도 갈게요") == true }
        bob.syncNow(); bob.openChat(g)
        bob.reply(g, "김밥 최고예요", carolsLine.id)
        alice.syncNow()
        alice.send(g, "날씨 좋대요 ☀️ 물 꼭 챙기세요")
        bob.syncNow(); carol.syncNow()
        bob.send(g, "넵 ㅎㅎ")
        val voice = ByteArray(app.tree.shared.media.Wav.RATE * 2 * 4) { i -> ((kotlin.math.sin(i / 40.0) * (i % 9000) / 60).toInt()).toByte() }
        bob.sendMedia(g, app.tree.shared.media.Wav.encode(voice), "voice.wav", "audio/wav", AppModel.plainFile().copy(voice = true, durationMs = 4000u))
        val created = carol.createPoll(g, "몇 시에 만날까요?", listOf("9시", "10시", "11시"), closeIn = 8 * 3600L, addOptions = true)
        // Carol has Secretgram Premium: her name colour, reply emoji and status show to the others.
        System.getenv("TREE_ADMIN")?.let { admin ->
            val c = java.net.URI("$url/v1/accounts/${carol.state.value.account}/premium").toURL().openConnection() as java.net.HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("X-Tree-Admin", admin); c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write("""{"until": ${System.currentTimeMillis() / 1000 + 30 * 86400}}""".toByteArray()) }
            assertTrue(c.responseCode == 200)
            carol.refreshPremium()
            assertTrue(carol.setPremiumLook(uniffi.tree_ffi.PremiumLook(4u, "🌲", "⛰️", null)))
            carol.syncNow()
        }
        // Notes to self.
        alice.openNotes()
        alice.send(alice.state.value.notes!!, "등산화 끈 바꾸기")
        alice.openChat(null)
        // Last seen: Alice and Bob share it (user.last_seen on both sides); Carol does not.
        alice.setFeature("user.last_seen", true)
        bob.setFeature("user.last_seen", true)
        bob.syncNow()
        bob.announceSeen()
        // Unread in the list, and someone typing in the group.
        alice.syncNow()
        carol.typing(g, true)
        bob.typing(dm, true)
        alice.syncNow()
        alice.loadContacts()

        val pa = phone(alice)
        shot("02-chats-dark", alice, pa, TreeNav(), dark = true)
        shot("03-chats-light", alice, pa, TreeNav(), dark = false)

        alice.openChat(g)
        alice.syncNow()
        val chatNav = TreeNav().apply { push(Route.Chat(g)) }
        shot("04-group-dark", alice, pa, chatNav, dark = true)
        shot("05-group-light", alice, pa, chatNav, dark = false)
        shot("06-group-info-dark", alice, pa, TreeNav().apply { push(Route.ChatInfo(g)) }, dark = true)

        alice.openChat(dm)
        shot("07-dm-dark", alice, pa, TreeNav().apply { push(Route.Chat(dm)) }, dark = true)
        shot("07b-dm-info-dark", alice, pa, TreeNav().apply { push(Route.ChatInfo(dm)) }, dark = true)
        shot("07c-safety-dark", alice, pa, TreeNav().apply { push(Route.Safety(dm, bob.state.value.account)) }, dark = true)
        alice.openChat(null)

        shot("08-settings-dark", alice, pa, TreeNav().apply { tab = Tab.SETTINGS }, dark = true)
        shot("09-profile-dark", alice, pa, TreeNav().apply { tab = Tab.PROFILE }, dark = true)
        shot("10-contacts-dark", alice, pa, TreeNav().apply { tab = Tab.CONTACTS }, dark = true)
        shot("11-privacy-dark", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("privacy")) }, dark = true)
        alice.botFather.greet()
        alice.botFather.send("/newbot")
        alice.botFather.send("Hike Weather")
        alice.botFather.send("hikeweather_bot")
        alice.botFather.send("/mybots")
        alice.botFather.lines.value.last().let { l -> alice.botFather.press(l.id, l.inline[0][0].data) }
        shot("21-botFather-dark", alice, pa, TreeNav().apply { push(Route.BotFather) }, dark = true)
        shot("22-botFather-light", alice, pa, TreeNav().apply { push(Route.BotFather) }, dark = false)
        shot("23-chats-botFather", alice, pa, TreeNav(), dark = true)

        // 화면 settings, and the group chat in a bigger text size, then compact on a plain background.
        shot("24-look-dark", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("look")) }, dark = true)
        Looks.update { it.copy(textScale = 1.3f) }
        shot("25-look-large-light", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("look")) }, dark = false)
        shot("26-group-large-text", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true)
        Looks.update { it.copy(textScale = 1f, compact = true, wallpaper = false) }
        shot("27-group-compact-plain", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)
        assertTrue(File("$dir/phone.db.look").readText().contains("compact=true"))
        Looks.update { Look() }
        shot("28-chat-settings", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("chats")) }, dark = true)

        // Wallpapers (docs/WALLPAPER_PREMIUM_SPEC.md A): list, colours, preview, a chat with a preset and its own one.
        shot("60-wallpapers-light", alice, pa, TreeNav().apply { push(Route.Wallpapers()) }, dark = false)
        shot("61-wallpapers-dark", alice, pa, TreeNav().apply { push(Route.Wallpapers()) }, dark = true)
        shot("62-wallpaper-colors", alice, pa, TreeNav().apply { push(Route.Wallpapers(colors = true)) }, dark = false)
        shot("63-wallpaper-preview", alice, pa, TreeNav().apply { push(Route.WallpaperPreview(dm, Wallpaper.PRESETS_DAY[2].spec())) }, dark = false)
        shot("64-chat-night-default", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true)
        Looks.setWallpaper(false, Wallpaper.PRESETS_DAY[9])
        shot("65-chat-preset-light", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)
        Looks.setWallpaper(false, null)
        assertTrue(alice.wallpapers.set(dm, Wallpaper.COLORS_DAY[3], null, false))
        shot("66-chat-own-wallpaper", alice, pa, TreeNav().apply { push(Route.Chat(dm)) }, dark = false)

        // Ghost mode: what Bob deletes and edits stays on Alice's device, faded.
        alice.setFeature("user.ghost_keep_deleted", true)
        alice.setFeature("user.ghost_keep_edits", true)
        alice.setFeature("user.ghost_offline", true)
        bob.syncNow(); bob.openChat(g)
        bob.send(g, "아 방금 건 잘못 보냈어요")
        val oops = bob.state.value.messages.last { it.text == "아 방금 건 잘못 보냈어요" }
        bob.send(g, "토요일 8시로 바꿔요")
        val changed = bob.state.value.messages.last { it.text == "토요일 8시로 바꿔요" }
        alice.syncNow()
        bob.deleteForAll(g, oops.id)
        bob.edit(g, changed.id, "토요일 9시로 바꿔요")
        alice.syncNow(); alice.openChat(g)
        assertTrue(alice.state.value.ghosts[oops.id]?.any { it.kind == "deleted" } == true)
        shot("29-ghost-group", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true)
        shot("30-ghost-settings", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("ghost")) }, dark = true)
        shot("31-ghost-light", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = false)
        // Responsive: a small phone, and settings at computer width.
        shot("32-small-group", alice, pa, TreeNav().apply { push(Route.Chat(g)) }, dark = true, small = true)
        shot("33-small-chats", alice, pa, TreeNav(), dark = false, small = true)
        shot("34-desktop-settings", alice, DesktopPlatform(alice, scope), TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("privacy")) }, dark = true, phone = false)
        shot("35-privacy-security", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("privacy")) }, dark = false)
        shot("36-chat-settings-full", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("chats")) }, dark = true)
        carol.syncNow(); carol.openChat(g); carol.clearMessages()
        shot("38-premium-carol", carol, phone(carol), TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("premium")) }, dark = true)
        alice.createFolder("산악회")
        alice.setFolderRules("산악회", uniffi.tree_ffi.FolderRules(false, false, true, true, false, false, false, false, emptyList()))
        shot("39-folder-edit", alice, pa, TreeNav().apply { push(Route.FolderEdit("산악회")) }, dark = true)
        shot("40-chats-folders", alice, pa, TreeNav(), dark = false)
        alice.archive(dc, true)
        shot("41-archive-row", alice, pa, TreeNav(), dark = true)
        shot("42-archive-settings", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("archive")) }, dark = true)
        alice.archive(dc, false)
        shot("37-faq", alice, pa, TreeNav().apply { tab = Tab.SETTINGS; push(Route.Settings("faq")) }, dark = true)
        // Group management pages (reference ChatEditActivity order).
        alice.openChat(g)
        assertTrue(alice.setGroupAbout(g, "매주 토요일 북한산·도봉산 산행 모임"))
        assertTrue(alice.createNamedInviteLink(g, 86400L, 10, "카톡방 공유용") != null)
        assertTrue(alice.setChatFeature(g, "chat.slow_mode", true, "1m"))
        assertTrue(alice.setAllowedReactions(g, listOf("👍", "🔥", "⛰️")))
        alice.syncNow(); alice.openChat(g)
        assertTrue(alice.state.value.groups.info?.about != null)
        shot("45-group-edit", alice, pa, TreeNav().apply { push(Route.ChatInfo(g)); push(Route.GroupAdmin(g, "edit")) }, dark = true)
        shot("46-group-permissions", alice, pa, TreeNav().apply { push(Route.GroupAdmin(g, "permissions")) }, dark = false)
        shot("47-group-links", alice, pa, TreeNav().apply { push(Route.GroupAdmin(g, "links")) }, dark = true)
        shot("48-group-reactions", alice, pa, TreeNav().apply { push(Route.GroupAdmin(g, "reactions")) }, dark = true)
        shot("49-group-admins", alice, pa, TreeNav().apply { push(Route.GroupAdmin(g, "admins")) }, dark = false)
        shot("50-group-info-about", alice, pa, TreeNav().apply { push(Route.ChatInfo(g)) }, dark = true)
        alice.openChat(null)
        alice.openChat(null)
        // Chat extras: a quote reply, a quiz, a checklist and a contact card.
        bob.syncNow(); bob.openChat(dm)
        bob.send(dm, "토요일 코스는 북한산 백운대예요. 초보도 갈 만해요.")
        alice.syncNow(); alice.openChat(dm)
        val course = alice.state.value.messages.last { it.text?.startsWith("토요일 코스") == true }
        assertTrue(alice.send(dm, "좋아요! 저도 처음이에요", replyTo = course.id, quote = "초보도 갈 만해요"))
        assertTrue(alice.send(dm, "__꼭__ 읽어봐요: [등산로 안내](https://example.com/trail) · https://example.org", formatted = true))
        val quiz = alice.createPoll(dm, "백운대 높이는?", listOf("736m", "836m", "936m"), correct = 1, explanation = "북한산 최고봉 836m")
        assertTrue(quiz != null)
        assertTrue(alice.createTodo(dm, "준비물", listOf("물 1L", "등산화", "간식"), othersAdd = true, othersMark = true) != null)
        // An album of three pictures with a caption; the last one hidden as a spoiler.
        val albumId = uniffi.tree_ffi.newAlbumId()
        listOf(0xFF4C8C4A.toInt(), 0xFF3B82F6.toInt(), 0xFFE0A030.toInt()).forEachIndexed { i, c ->
            val pic = app.tree.shared.media.Raster(640, 480, IntArray(640 * 480) { p -> if ((p % 640) / 80 % 2 == (p / 640) / 80 % 2) c else (c and 0x00FFFFFF) or 0xCC000000.toInt() })
            assertTrue(alice.sendMedia(dm, DesktopMedia.jpeg(pic), "산$i.jpg", "image/jpeg",
                AppModel.picture(640, 480, DesktopMedia.thumbnail(pic)).copy(album = albumId, caption = if (i == 0) "백운대 가는 길 **사진**" else null, captionFormatted = i == 0, spoiler = i == 2)))
        }
        bob.syncNow(); bob.openChat(dm)
        bob.vote(dm, quiz!!, listOf(0))
        val todo = bob.state.value.messages.last { it.kind == "todo" }
        assertTrue(bob.markTodo(dm, todo.id, 1, true))
        assertTrue(bob.sendContact(dm, carol.state.value.account, "캐롤"))
        assertTrue(bob.send(dm, "> 토요일 9시 구파발역 2번 출구\n> 물·간식 각자\n좋아요, 저는 김밥 챙길게요", formatted = true))
        assertTrue(bob.send(dm, "그 시간이면 딱이에요", extReply = uniffi.tree_ffi.ExtReplyInfo("정원", "10시에 구파발역 2번 출구에서 만나요", "주말 등산 모임 🌲")))
        alice.syncNow(); alice.openChat(dm)
        val r = alice.state.value.messages.last { it.text == "좋아요! 저도 처음이에요" }
        assertTrue(r.quote == "초보도 갈 만해요")
        assertTrue(alice.state.value.messages.last().extReply?.chat == "주말 등산 모임 🌲")
        assertTrue(alice.state.value.rich.todos.values.single().tasks[1].doneBy != null)
        shot("43-chat-extras-dark", alice, pa, TreeNav().apply { push(Route.Chat(dm)) }, dark = true)
        bob.clearMessages()
        shot("44-chat-extras-light", bob, phone(bob), TreeNav().apply { push(Route.Chat(dm)) }, dark = false)
        alice.openChat(null)

        alice.openChat(g)
        shot("12-desktop-light", alice, DesktopPlatform(alice, scope), TreeNav().apply { push(Route.Chat(g)) }, dark = false, phone = false)
        shot("13-desktop-dark", alice, DesktopPlatform(alice, scope), TreeNav().apply { push(Route.Chat(g)) }, dark = true, phone = false)

        // A private channel with a comment, and a public channel.
        val ch = alice.createChannel("산악회 소식")!!
        alice.invite(ch, bob.state.value.account); bob.syncNow(); bob.accept(ch)
        alice.syncNow(); alice.openChat(ch)
        alice.setChatFeature(ch, "channel.comments", true)
        alice.send(ch, "이번 달 정기 산행은 둘째 주 토요일이에요. 장소는 곧 공지할게요.")
        bob.syncNow(); bob.openChat(ch)
        val post = bob.state.value.messages.last { it.kind == "text" }
        bob.commentOn(ch, post.id, "참석할게요!")
        alice.syncNow(); alice.openChat(ch)
        shot("17-channel-dark", alice, pa, TreeNav().apply { push(Route.Chat(ch)) }, dark = true)
        shot("18-comments-dark", alice, pa, TreeNav().apply { push(Route.Comments(ch, post.id)) }, dark = true)
        alice.openChat(null)
        val space = alice.createPublic("channel", "Tree 소식", "treenews", "트리 업데이트 소식")
        if (space != null) {
            alice.postPublic("새 디자인이 나왔어요.")
            shot("19-public-space-dark", alice, pa, TreeNav().apply { push(Route.PublicSpace(space)) }, dark = true)
            alice.openPublic(null)
        }
        shot("20-public-dark", alice, pa, TreeNav().apply { push(Route.Public) }, dark = true)

        // The photo editor on a made-up picture (sky, ground, a sun).
        val pic = app.tree.shared.media.Raster(1200, 900).also { r ->
            for (y in 0 until r.height) for (x in 0 until r.width) {
                val sun = (x - 860) * (x - 860) + (y - 260) * (y - 260) < 110 * 110
                r[x, y] = when { sun -> 0xFFFFD54F.toInt(); y < 560 -> (0xFF shl 24) or ((90 + y / 8) shl 16) or ((150 + y / 10) shl 8) or 235; else -> 0xFF2E7D32.toInt() }
            }
        }
        ImageComposeScene(width = 412 * 2, height = 900 * 2, density = Density(2f)) {
            app.tree.ui.TreeTheme(dark = true, font = Fonts.app) { app.tree.ui.PhotoEditor(alice, pa, g, pic, "photo", true, false) {} }
        }.use { scene ->
            scene.render(0); Thread.sleep(300)
            File(out, "16-editor.png").writeBytes(scene.render(500_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }

        // Linking a computer: its QR code, then the digits.
        val desk = AppModel(this, Dispatchers.IO)
        val text = desk.startLinkNewDevice("$dir/desk.db", "pw", "정원", url)!!
        shot("14-link-qr", desk, phone(desk), TreeNav(), dark = true)
        alice.useScanned(text, app.tree.shared.qr.CodeKind.DEVICE_LINK)
        desk.pollNewDevice()
        shot("15-link-code", desk, phone(desk), TreeNav(), dark = true)
        desk.confirmNewDevice(false)
        alice.closeLink()
        alice.stop(); bob.stop(); carol.stop()
    }
}
