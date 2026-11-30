# BotFather(@BotFather) 사양: 텔레그램 @BotFather 명령 + 미니앱(Mini Apps)

상태: BotFather 명령 31개 구현 (5.1 표), 미니앱 화면·Bot API 넓히기는 남음. 작성 2026-11-29.
이름: 앱 안 도우미 봇은 **BotFather**(@BotFather, 영어 이름 그대로). 정원 결정 2026-11-29 ("봇마더 말고 botfather로").
예전 이름 정원사(@gardenerbot)·봇마더(@BotMother)는 서버 예약어로 계속 막아 둠 (`crates/tree-server/src/bots.rs:168`).
코드: `apps/shared/.../BotFather.kt`, `BotFatherStrings.kt`, `apps/ui/.../BotFatherScreen.kt`.

> **변호사 확인 필요**: "BotFather"는 기준 앱 회사가 쓰는 봇 이름 그대로이고(CLAUDE.md 규칙 2는 기준 앱 이름 사용 금지),
> 미니앱 호환용 JS 이름 `window.Telegram.WebApp`도 상표 문제가 생길 수 있다 (CLAUDE.md 규칙 2·8). 아래 7.6 참고.

**받은 공식 문서 (모두 2026-11-29에 받음):**

| 문서 | URL | 판 |
|---|---|---|
| Bot features (BotFather 절 포함) | https://core.telegram.org/bots/features#botfather | — |
| Bot API | https://core.telegram.org/bots/api | **Bot API 10.5** (2026-11-22) |
| Mini Apps | https://core.telegram.org/bots/webapps | 최근 변경: Bot API 10.1 (2026-06-11), 스크립트 `telegram-web-app.js?65` |
| Inline bots | https://core.telegram.org/bots/inline | — |
| Games | https://core.telegram.org/bots/games | — |
| Payments / Stars | https://core.telegram.org/bots/payments , https://core.telegram.org/bots/payments-stars | — |
| Bot FAQ | https://core.telegram.org/bots/faq | — |
| Tutorial | https://core.telegram.org/bots/tutorial | — |
| MTProto 쪽 미니앱 | https://core.telegram.org/api/bots/webapps | — |

참고: `https://core.telegram.org/bots/features#botfather-commands`라는 앵커는 따로 없다. 명령 목록은
같은 페이지의 "Edit bots / Edit settings / Manage games" 절에 있다. 공식 문서는 스스로 "전체 목록의
최신 기준은 @BotFather 자체(/ 를 눌러 보기)"라고 적는다. 그래서 아래 명령표의 **출처** 칸은
- **D** = core.telegram.org 문서에 그대로 있음,
- **H** = 문서에는 없고 @BotFather의 `/help` 화면에만 있다고 알려짐 (공개 해설 글: https://vikesh.me/blog/telegram-bots-botfather/ , https://docs.telegram-mini-apps.com/platform/creating-new-app ). 실제 @BotFather에서 한 번 더 확인 필요.
- 각 명령의 "묻는 순서·답하는 말"은 문서에 문구가 없는 것이 많다. 문서에 있는 것은 그대로, 없는 것은 "관찰된 동작(문구는 확인 필요)"으로 적었다.

---

## 1. 지금 우리 것 (기준선)

출처: `apps/shared/src/main/kotlin/app/tree/shared/Gardener.kt`(지금 `BotFather.kt`로 이름 바뀌는 중), `GardenerStrings.kt`,
`apps/ui/src/main/kotlin/app/tree/ui/GardenerScreen.kt`, `crates/tree-server/src/bots.rs`, `crates/tree-server/src/lib.rs:315-326`,
`crates/tree-bot-gateway/src/lib.rs:534-613`, `docs/PARITY.md` 13절.

### 1.1 도우미 봇의 명령 (17개 + 숨은 `/start`, `/publish`)

대화는 **기기 안에서만** 돌고(서버로 안 감), 서버에 보내는 것은 계정이 원래 하는 호출뿐이다. 토큰은 화면에 한 번 보여 주고 복사 버튼을 단다.

| 우리 명령 | 하는 일 | BotFather 대응 |
|---|---|---|
| `/newbot` | **아이디(username)만** 묻는다 (5–32자, a-z 0-9 _, 글자로 시작, `bot`으로 끝남). 만들면 토큰을 보여 줌 | `/newbot` (텔레그램은 표시 이름 → 아이디 두 단계) |
| `/mybots` | 내 봇 목록을 글로 (토큰 켜짐/꺼짐, 게이트웨이 수) + 봇마다 `/token @x` 버튼 | `/mybots` (텔레그램은 인라인 버튼 메뉴) |
| `/token` | **항상 새 토큰**을 만들고 옛 토큰은 바로 멈춤 | `/token` |
| `/revoke` | 토큰 끄기 (봇 멈춤) | `/revoke` |
| `/setdescription` | 소개 (서버 한도 512자) | `/setdescription` |
| `/setcommands` | 한 줄에 하나 `/명령 설명` (서버 한도: 100개, 이름 1–32자 a-z0-9_, 설명 ≤256자) | `/setcommands` (텔레그램 형식은 `명령 - 설명`) |
| `/setprivacy` | 그룹 프라이버시 모드 켜기/끄기 (기본 켜짐) | `/setprivacy` |
| `/setjoingroups` | 그룹에 넣을 수 있음 켜기/끄기 (기본 켜짐) | `/setjoingroups` |
| `/setinline` | 인라인 모드 켜기/끄기 (자리표시 글 없음) | `/setinline` |
| `/setdirectory` | 봇 목록(디렉터리)에 보이기 | (우리만) |
| `/deletebot` | 봇 아이디를 그대로 쳐야 지움 | `/deletebot` |
| `/newpack` → 사진 → 이모지 → `/publish` | 스티커 팩 만들기 (최대 120장, 이름 64자) | 텔레그램은 별도 봇 @Stickers 몫 |
| `/addpack`, `/mypacks`, `/delpack` | 스티커 팩 추가·목록·빼기 | (@Stickers 몫) |
| `/cancel`, `/help`(=`/start`) | 그만두기, 명령 보기 | `/cancel`, `/help`, `/start` |

여러 봇이면 `/token @x`처럼 이름을 붙이거나, 안 붙이면 "어느 봇이요?" 버튼을 띄운다(텔레그램과 같은 흐름).

### 1.2 서버의 봇 관리 API (텔레그램 Bot API와 별개, 우리 서명 요청)

`crates/tree-server/src/lib.rs:315-326`

| 경로 | 하는 일 |
|---|---|
| `POST /v1/bots`, `GET /v1/bots` | 봇 만들기(작업증명 PoW + 가입 예산, 주인당 최대 `MAX_BOTS_PER_OWNER`=20), 내 봇 목록 |
| `GET/DELETE /v1/bots/{id}` | 보기, 지우기 |
| `PUT /v1/bots/{id}/profile` | 소개·명령 목록 (평문, 모두에게 보임) |
| `POST /v1/bots/{id}/features/{key}/apply\|release` | `bot.privacy_mode`, `bot.join_groups`, `bot.inline`, `bot.directory` 켜고 끄기. `bot.pay_out_points`·`bot.payments`·`bot.tips`는 **영구 잠김(AlwaysOff)** |
| `POST /v1/bots/{id}/token/rotate\|revoke` | 토큰 새로·끄기. 서버는 토큰의 HMAC만 보관 → **지금 토큰을 다시 보여 줄 수 없음** |
| `POST /v1/bots/{id}/stop` | 사람이 봇을 차단 |
| `POST /v1/bots/lookup`, `GET /v1/bots/directory`, `GET /v1/bots/by-username/{name}` | 찾기 |
| `POST /v1/bots/gateway/challenge\|register`, `GET /v1/bots/gateway/me` | 게이트웨이 기기 등록 (봇 1대 = MLS 기기 1대) |

서버에 없는 봇 정보 칸: 표시 이름(name), 짧은 소개(about), 프로필 사진, 소개 그림, 언어별 문구, 명령 범위(scope), 메뉴 버튼, 미니앱, 도메인, 인라인 자리표시 글·위치·피드백, 주인 넘기기.

### 1.3 텔레그램식 Bot API로 지금 되는 메서드: **110 / 194** (2026-11-29 W-bots; W-botapi 39, 전에는 8)

`crates/tree-bot-gateway/src/lib.rs`·`myself.rs`·`messages.rs` (`/bot<token>/<method>` 또는 `/v1/<method>` + Bearer; JSON·폼·multipart):
- 처음 8개: `getUpdates`, `setWebhook`, `deleteWebhook`, `getWebhookInfo`, `getMe`(이제 BotFullInfo 전부), `sendMessage`(text, reply_to_message_id·reply_parameters, `inline_keyboard`의 `callback_data` 버튼만), `answerCallbackQuery`, `leaveChat`.
- 봇 자신 14: `setMyCommands`·`deleteMyCommands`·`getMyCommands`(범위 7종 + 언어), `setMyName`·`getMyName`, `setMyDescription`·`getMyDescription`, `setMyShortDescription`·`getMyShortDescription`(언어별), `setMyProfilePhoto`·`removeMyProfilePhoto`, `setMyDefaultAdministratorRights`·`getMyDefaultAdministratorRights`, `setMySettings`. BotFather와 **같은 저장소**(서버 `bots::apply_profile`, 게이트웨이 기기 서명 `PUT /v1/bots/gateway/profile`, 언어·범위·대화별은 `migrations/0019_bot_api.sql`).
- 대화 관리 2: `setChatMenuButton`·`getChatMenuButton`(기본 버튼 + 1:1 대화별; 사람 앱은 `GET /v1/bots/{id}/chats/{chat}`로 읽음).
- 연결 2: `logOut`, `close`(게이트웨이를 멈춤, close는 시작 후 10분 안엔 429).
- 메시지 13: `editMessageText`, `deleteMessage`, `deleteMessages`, `sendChatAction`(typing), `pinChatMessage`, `unpinChatMessage`, `unpinAllChatMessages`, `sendPoll`, `stopPoll`, `sendLocation`, `editMessageLiveLocation`, `stopMessageLiveLocation`, `setMessageReaction`.
- W-bots 71개 더(2026-11-29): 파일 보내기 8(사진·문서·영상·GIF·음성·음악·영상 메시지·앨범)·getFile(+`/file/bot<token>/…`)·전달/복사 4·sendVenue·sendContact(전화번호 대신 계정 카드)·sendDice(서버 서명)·sendSticker·getUserProfilePhotos·editMessageCaption·editMessageReplyMarkup, answerInlineQuery, 대화 관리 20(getChat·멤버·차단/해제·제한·관리자 지정·제목·설명·사진·권한·초대 링크·가입 요청), 주제 12 + getForumTopicIconStickers, 스티커 세트 14, 게임 3(sendGame·setGameScore·getGameHighScores). `reply_markup` 종류 전부(인라인 버튼 9종, 답장 키보드·제거·ForceReply), `parse_mode`(HTML·MarkdownV2·Markdown)·entities. 코드: 엔진 `crates/tree-client/src/bot_kit.rs`, 게이트웨이 `rich.rs`·`markup.rs`·`parse.rs`·`inline.rs`·`chats.rs`·`stickersets.rs`, 서버 `dice.rs`.
`docs/PARITY.md` 13절의 ✅ 표시와 같고, 기준과 다른 점(엔진 한도)도 거기 적었다. 미니앱 메서드(`answerWebAppQuery`, `savePreparedInlineMessage`, `savePreparedKeyboardButton`, `sendChatJoinRequestWebApp`, `answerChatJoinRequestQuery`)는 아직 없다. 버튼은 종류 전부 된다(`callback_data`·`url`·`login_url`·`switch_inline_query*`·`copy_text`·`callback_game`·`web_app`; `web_app` 화면은 미니앱 작업).

---

## 2. @BotFather 명령 전체

출처: https://core.telegram.org/bots/features#botfather (Creating a new bot, About text, Generating an authentication token, Transfer ownership, Edit bots, Edit settings, Manage games), https://core.telegram.org/bots/inline , https://core.telegram.org/bots/games , https://core.telegram.org/bots/webapps (Menu button, Attachment menu), 그리고 H 표시는 위 해설 글.

공통 동작 (모든 "봇 하나에 대한" 명령): 명령을 보내면 BotFather가 내 봇들을 **답장 키보드 버튼**(`@아이디` 하나씩)으로 보여 주고 "Choose a bot to …"라고 묻는다. 봇을 고르면 값을 묻고, 받으면 "Success! …" 로 끝낸다. 언제든 `/cancel`로 그만둔다. (문구는 관찰된 동작, 확인 필요)

### 2.1 봇 만들기·목록

| 명령 | 출처 | 묻는 순서 | 제약 | 답 |
|---|---|---|---|---|
| `/newbot` | D | ① "새 봇의 **이름**(name)?" ② "이제 **아이디**(username). `bot`으로 끝나야 함 (예: TetrisBot, tetris_bot)" | 이름: 연락처 등에 보이는 표시 이름 (API `setMyName` 기준 0–64자). 아이디: **5–32자**, 대소문자 구분 없음, 라틴 문자·숫자·`_`만, **`bot`으로 끝남**, **나중에 못 바꿈**. (프리미엄 사용자는 Bot API 10.4부터 보조 아이디로 `agent`·`ai`·`app`·`game`·`gay` 끝도 봇 2개까지 가능 — 관리 봇 생성 시) | 축하 + `t.me/<아이디>` 링크 + **토큰** (`110201543:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw` 꼴, `봇ID:비밀`) + "토큰을 안전하게 보관, 누구든 봇을 조종할 수 있음" + Bot API 문서 링크. 실패: 이미 있음 / 잘못된 아이디 → 다시 묻기 |
| `/mybots` | D | 봇 목록 **인라인 버튼** → 봇 고르면 아래 2.6 메뉴 | — | 메뉴 메시지 (같은 메시지를 고쳐 가며 이동) |
| `/cancel` | D | — | — | 하던 명령 취소 ("The command … has been cancelled") |
| `/help`, `/start` | H | — | — | 명령 전체 목록 (분류: Bots / Edit Bots / Bot Settings / Web Apps / Games) |

### 2.2 봇 고치기 (Edit bots)

| 명령 | 출처 | 묻는 순서 | 제약 | 답 |
|---|---|---|---|---|
| `/setname` | D | 봇 고르기 → 새 이름 | 0–64자 (API 기준). 아이디는 안 바뀜 | Success |
| `/setdescription` | D | 봇 고르기 → 새 소개 | **≤512자**. 빈 대화창에 "What can this bot do?" 상자로 보임. 언어별로 지정 가능(API `language_code`) | Success |
| `/setabouttext` | D | 봇 고르기 → 새 짧은 소개 | **≤120자**. 프로필에 보이고, 봇 링크를 공유할 때 함께 감 | Success |
| `/setuserpic` | D | 봇 고르기 → 사진 보내기 | 사진 (해설 글: 최소 150×150). 프로필에서 영상 프로필도 가능 | Success |
| `/setcommands` | D | 봇 고르기 → 목록을 한 메시지로, 한 줄에 `command - Description` | 명령 **1–32자** 소문자·숫자·`_`, 설명 **1–256자**, 최대 **100개** (API `BotCommand`·`setMyCommands`). 보낼 때마다 **전체를 덮어씀**. `/empty` = 목록 비우기 (H) | Success, command list updated |
| `/deletebot` | D | 봇 고르기 → 확인 문장을 그대로 치라고 함 (관찰: "Yes, I am totally sure.") | 되돌릴 수 없음. 아이디가 풀림 | Done, bot deleted |
| `/setdomain` | D | 봇 고르기 → 도메인 | 로그인 위젯(Telegram Login)용 사이트 도메인 연결 (https://core.telegram.org/widgets/login) | Success |
| (메뉴만) Edit Description Picture | D | `/mybots` → Edit Bot → Edit Description Picture → 사진/영상 | 소개 상자 위 그림·영상 | Success |

### 2.3 봇 설정 (Edit settings / Bot Settings)

| 명령 | 출처 | 묻는 순서 | 제약·의미 | 답 |
|---|---|---|---|---|
| `/token` | D | 봇 고르기 | "토큰이 새었거나 잃어버렸을 때 **새 토큰 만들기**" (문서). 옛 토큰은 무효 | 새 토큰 |
| `/revoke` | H | 봇 고르기 | 지금 토큰 끊기 (새로 받을 때까지 봇 멈춤) | 새 토큰 또는 끊김 알림 |
| `/setinline` | D | 봇 고르기 → **자리표시 글**(placeholder: `@봇 ` 뒤 입력칸에 보임) | 인라인 모드 켜기 (끄기는 같은 명령에서 고름 — 관찰) | Success, inline settings updated |
| `/setinlinegeo` | D | 봇 고르기 → Enable/Disable | 인라인 질의마다 사용자 위치 요청 (사용자가 허락) | Success |
| `/setinlinefeedback` | D | 봇 고르기 → 비율 고르기 | 사용자가 고른 인라인 결과를 `chosen_inline_result`로 받기. 많을 땐 **1/10, 1/100, 1/1000**만 받기 권장 (API `setMySettings.inline_feedback_share_denominator` ∈ {0,1,10,100,1000}) | Success |
| `/setjoingroups` | D | 봇 고르기 → Enable/Disable | 그룹에 넣을 수 있나 | Success |
| `/setprivacy` | D | 봇 고르기 → Enable/Disable | 켜짐(기본): 그룹에서 `/command@this_bot`, 이 봇이 마지막으로 말했을 때의 일반 명령, 이 봇 경유 인라인 메시지, 봇에게 온 답장만 받음. 서비스 메시지·1:1은 항상 받음. 끄면 다른 봇 것 빼고 전부 | Success |
| `/setmenubutton` | D (webapps) | 봇 고르기 → 미니앱 URL → 버튼 글 | 1:1 대화창 왼쪽 아래 메뉴 버튼을 미니앱 열기로. 모든 사용자에게 같은 버튼 (사람마다 다르게는 API `setChatMenuButton`) | Success |
| `/setattach` | D (webapps) | **테스트 서버에서만** (실서버는 큰 광고주만). 봇 고르기 → 첨부 메뉴로 열 URL | 첨부(클립) 메뉴에 봇 넣기, 열 수 있는 대화 종류(1:1·그룹·슈퍼그룹·채널) 고르기 | Success |

### 2.4 미니앱 (Web Apps) — 직접 링크 앱

| 명령 | 출처 | 묻는 순서 (관찰, 확인 필요) | 제약 | 답 |
|---|---|---|---|---|
| `/newapp` | H | 봇 고르기 → 제목(title) → 짧은 설명 → 사진 **640×360** → (선택) GIF 데모, `/empty`로 건너뛰기 → 미니앱 URL → **짧은 이름(short name)** | 짧은 이름은 링크 `https://t.me/<봇>/<짧은이름>`에 쓰임 (MTProto `botApp.short_name`, `inputBotAppShortName`). 한 봇에 여러 앱 가능 | 완료 + 직접 링크 |
| `/myapps` | H | 앱 고르기 → 인라인 메뉴 (Edit Title / Edit Description / Edit Photo / Edit GIF / **Edit Link(URL)** / Delete) | — | 메뉴 |
| `/listapps` | H | 봇 고르기 | — | 앱 목록 |
| `/editapp` | H | 앱 고르기 → 고칠 칸 | — | Success |
| `/deleteapp` | H | 앱 고르기 → 확인 | — | Deleted |

**메인 미니앱 (Main Mini App)** 은 명령이 아니라 메뉴: `/mybots` → 봇 → Bot Settings → **Configure Mini App** → Enable Mini App (URL), **Configure Splash Screen** (로딩 화면 아이콘·밝은/어두운 색, "Open Splash Screen Preview"), 기본 열림 높이(전체 / `mode=compact` 반 높이), 프로필 미리보기 사진·영상(언어별). 출처: webapps "Launching the main Mini App", features "Customizable Loading Screens".

### 2.5 게임

| 명령 | 출처 | 묻는 순서 | 답 |
|---|---|---|---|
| `/newgame` | D | 봇 고르기 → (게임 이용약관 동의 – 관찰) → 제목 → **설명** → **사진** (640×360 – 관찰) → (선택) **GIF 데모**, `/empty`로 건너뛰기 → **짧은 이름**(`sendGame`의 `game_short_name`) | 완료. "변경이 반영되는 데 몇 분 걸릴 수 있음" |
| `/mygames` | H | 게임 고르기 → 인라인 메뉴 (고치기/지우기) | 메뉴 |
| `/listgames` | D | — | 게임 목록 |
| `/editgame` | D | 게임 고르기 → 칸 | Success |
| `/deletegame` | D | 게임 고르기 → 확인 | Deleted |

### 2.6 `/mybots` 버튼 메뉴 구조

문서로 확인된 것은 **굵게**, 나머지는 관찰(확인 필요).

```
/mybots → [봇 목록 버튼들] → "Here it is: <이름> @<아이디>. What do you want to do with the bot?"
├─ API Token            → 지금 토큰 보기 + [Revoke current token]
├─ **Edit Bot**
│   ├─ Edit Name · Edit About · Edit Description · **Edit Description Picture** · Edit Botpic · Edit Commands
│   └─ « Back to Bot
├─ **Bot Settings**
│   ├─ Inline Mode (켜기/끄기, Edit inline placeholder, Inline Location Data, Inline Feedback)
│   ├─ Allow Groups? · Group Privacy · Group Admin Rights · Channel Admin Rights
│   ├─ **Menu Button**
│   ├─ **Configure Mini App** (Enable Mini App · **Configure Splash Screen** · 열림 모드)
│   ├─ **Configure Attachment Menu** (테스트 서버) · Settings 항목 켜기(→ `settingsButtonClicked`)
│   ├─ Domain (/setdomain)
│   ├─ **Payments** (결제 대행사 연결, Stripe TEST/LIVE 토큰)
│   ├─ Business Mode(Secretary Mode) · Paid Broadcast · Threaded mode(1:1 주제) · 상태 알림 음소거 풀기
│   └─ « Back to Bot
├─ **Payments**          (위와 같은 곳, 문서: "Bot Settings / Payments")
├─ **Transfer Ownership** → 새 주인 고르기 (이 봇과 한 번이라도 대화한 사람만) → 확인. **영구**, 새 주인이 봇 메시지에 접근·삭제 가능
├─ **Delete Bot**        → 확인
└─ « Back to Bots List
```

### 2.7 명령 없이 BotFather **미니앱**에서만 켜는 것 (문서에 있음)

출처: https://core.telegram.org/bots/features (Managed Bots, Bot-to-Bot, Guest Bots, Business Bots), Bot API 10.5 `setMySettings`.
BotFather는 이제 같은 기능을 **미니앱 화면**으로도 제공한다("equivalent functionalities with a more modern UI").

| 켜는 것 | 하는 일 | 대응 API (`setMySettings` 인자, Bot API 10.5) |
|---|---|---|
| **Bot Management Mode** (관리 봇) | 이 봇이 **다른 사람 대신 봇을 만들고 관리**. 링크 `https://t.me/newbot/{관리봇}/{새아이디}?name={이름}` → 사용자가 확인하면 관리봇이 `managed_bot` 업데이트를 받고 `getManagedBotToken`, `replaceManagedBotToken`, `get/setManagedBotAccessSettings`(최대 10명 접근 제한)로 운영 | `can_manage_bots`, `KeyboardButtonRequestManagedBot` |
| **Guest Mode** | 멤버가 아니어도 `@봇` 언급/답장에 한 번 답함 (최대 3개 봇 동시 언급). 대화 기록·멤버 목록 접근 없음 | `supports_guest_queries`, `answerGuestQuery` |
| **Bot-to-Bot Communication Mode** | 그룹·1:1·비즈니스에서 봇끼리 대화. 무한 반복 방지 의무 | `can_communicate_with_bots` |
| **Secretary Mode** (Business) | 사용자 계정에 연결되어 대신 답장 | `can_connect_to_business` |
| 1:1 주제(Threaded) | 봇 1:1 대화에 주제·옆 막대 | `has_topics_enabled`, `allows_users_to_create_topics`, `has_topic_sidebar` |
| 가입 요청 처리 봇 | 가입 요청 시 미니앱 띄우기 | `supports_join_request_queries` |
| Paid Broadcast | 초당 1000개까지, 30개 초과분 0.1 Star씩 (잔액 10만 Star·MAU 10만 이상) | — (💰) |
| Status alerts | 응답률 낮으면 BotFather가 알림 (음소거 8시간/1주) | — |

### 2.8 BotFather 명령 개수

| 묶음 | 명령 | 수 |
|---|---|---|
| 봇 | /newbot /mybots | 2 |
| 봇 고치기 | /setname /setdescription /setabouttext /setuserpic /setcommands /deletebot /setdomain | 7 |
| 봇 설정 | /token /revoke /setinline /setinlinegeo /setinlinefeedback /setjoingroups /setprivacy /setmenubutton /setattach | 9 |
| 미니앱 | /newapp /myapps /listapps /editapp /deleteapp | 5 |
| 게임 | /newgame /mygames /listgames /editgame /deletegame | 5 |
| 기타 | /cancel | 1 |
| **관리 명령 합계** | | **29** (문서 D 22개 + /help에만 H 7개) |
| 일반 | /start /help | +2 → **31** |
| 입력 중 키워드 | /empty (값 비우기·건너뛰기) | (명령 아님) |

---

## 3. 미니앱 (Mini Apps, 옛 이름 Web Apps)

출처: https://core.telegram.org/bots/webapps (전체), https://core.telegram.org/api/bots/webapps .

### 3.1 띄우는 방법 (문서: "seven different ways" + 가입 요청 = 8가지)

| # | 방법 | 어떻게 | initData에 오는 것 | 메시지 보내기 |
|---|---|---|---|---|
| 1 | **메인 미니앱** (프로필 "Launch app" 버튼) | BotFather에서 설정. 링크 `https://t.me/<봇>?startapp[=값][&mode=compact]` | user, `start_param`, `chat_type`, `chat_instance` | 직접 못 보냄 (인라인 모드로 넘김) |
| 2 | **답장 키보드 버튼** `KeyboardButton.web_app` | 1:1 대화만 | **비어 있음** | `WebApp.sendData(data)` ≤4096바이트 → 봇이 `web_app_data` 서비스 메시지 받음, 앱 닫힘 |
| 3 | **인라인 버튼** `InlineKeyboardButton.web_app` | 1:1 대화만 | user, `query_id` 등 | 봇이 `answerWebAppQuery(query_id, InlineQueryResult)`로 사용자 이름으로 메시지 보내고 앱 닫음 |
| 4 | **메뉴 버튼** `MenuButtonWebApp` | `/setmenubutton` 또는 `setChatMenuButton` (사람마다 다르게 가능) | 3과 같음 | 3과 같음 |
| 5 | **인라인 모드** `InlineQueryResultsButton.web_app` | `answerInlineQuery`의 `button` | **비어 있음** | 못 보냄. `WebApp.switchInlineQuery`로 인라인 모드에 돌아가 사용자가 결과를 골라야 함 |
| 6 | **직접 링크** | `https://t.me/<봇>/<짧은이름>[?startapp=값][&mode=compact]` (7.6부터 기본 전체 높이) | user, `start_param`(GET `tgWebAppStartParam`), `chat_type`(sender/private/group/supergroup/channel), `chat_instance` | 못 보냄 (인라인 모드로) |
| 7 | **첨부 메뉴** | `/setattach`, 링크 `t.me/<봇>?startattach[=값]`, `t.me/<사람>?attach=<봇>`, `?startattach&choose=users+bots+groups+channels` | user, `receiver`(1:1 상대) 또는 `chat`, `query_id`, `start_param` | `answerWebAppQuery` (그 대화에 사용자 이름으로) |
| 8 | **가입 요청** (Bot API 10.1) | 가드 봇이 `chat_join_request`(+`query_id`) 받고 `sendChatJoinRequestWebApp(chat_join_request_query_id, web_app_url)` | user, chat, `chat_join_request_query_id` | 봇이 `answerChatJoinRequestQuery(id, approve\|decline\|queue)` |

그 밖에: 홈 화면 바로가기(`addToHomeScreen`, 8.0), 게임(`callback_game` 버튼 → 봇이 `answerCallbackQuery(url)`로 게임 URL), `login_url` 버튼(로그인 위젯 대체).

### 3.2 시작하기

`<script src="https://telegram.org/js/telegram-web-app.js?65"></script>`를 `<head>`에 넣으면 `window.Telegram.WebApp`이 생긴다.

### 3.3 `window.Telegram.WebApp` 최상위 멤버 (72 = 필드 33 + 메서드 39)

"Since" = 문서의 "Bot API x.y+" 표시, 표시가 없으면 변경 기록(Recent changes)에서 찾은 판, 둘 다 없으면 6.0(처음).

| # | Member | Kind | Type | Since | What it does |
|---|---|---|---|---|---|
| 1 | `initData` | field | String | 6.0 | A string with raw data transferred to the Mini App, convenient for validating data.WARNING: Validate data from this field before using it on the … |
| 2 | `initDataUnsafe` | field | WebAppInitData | 6.0 | An object with input data transferred to the Mini App.WARNING: Data from this field should not be trusted. You should only use data from initData on … |
| 3 | `version` | field | String | 6.1 | The version of the Bot API available in the user's Telegram app. |
| 4 | `platform` | field | String | 6.4 | The name of the platform of the user's Telegram app. |
| 5 | `colorScheme` | field | String | 6.0 | The color scheme currently used in the Telegram app. Either “light” or “dark”.Also available as the CSS variable var(--tg-color-scheme). |
| 6 | `themeParams` | field | ThemeParams | 6.0 | An object containing the current theme settings used in the Telegram app. |
| 7 | `isActive` | field | Boolean | 8.0+ | True, if the Mini App is currently active. False, if the Mini App is minimized. |
| 8 | `isExpanded` | field | Boolean | 6.0 | True, if the Mini App is expanded to the maximum available height. False, if the Mini App occupies part of the screen and can be expanded to the full … |
| 9 | `viewportHeight` | field | Float | 6.0 | The current height of the visible area of the Mini App. Also available in CSS as the variable var(--tg-viewport-height).The application can display … |
| 10 | `viewportStableHeight` | field | Float | 6.0 | The height of the visible area of the Mini App in its last stable state. Also available in CSS as a variable var(--tg-viewport-stable-height).The … |
| 11 | `headerColor` | field | String | 6.1 | Current header color in the #RRGGBB format. |
| 12 | `backgroundColor` | field | String | 6.1 | Current background color in the #RRGGBB format. |
| 13 | `bottomBarColor` | field | String | 7.10 | Current bottom bar color in the #RRGGBB format. |
| 14 | `isClosingConfirmationEnabled` | field | Boolean | 6.2 | True, if the confirmation dialog is enabled while the user is trying to close the Mini App. False, if the confirmation dialog is disabled. |
| 15 | `isVerticalSwipesEnabled` | field | Boolean | 7.7 | True, if vertical swipes to close or minimize the Mini App are enabled. False, if vertical swipes to close or minimize the Mini App are disabled. In … |
| 16 | `isFullscreen` | field | Boolean | 8.0 | True, if the Mini App is currently being displayed in fullscreen mode. |
| 17 | `isOrientationLocked` | field | Boolean | 8.0 | True, if the Mini App’s orientation is currently locked. False, if orientation changes freely based on the device’s rotation. |
| 18 | `safeAreaInset` | field | SafeAreaInset | 8.0 | An object representing the device's safe area insets, accounting for system UI elements like notches or navigation bars. |
| 19 | `contentSafeAreaInset` | field | ContentSafeAreaInset | 8.0 | An object representing the safe area for displaying content within the app, free from overlapping Telegram UI elements. |
| 20 | `BackButton` | field | BackButton | 6.1 | An object for controlling the back button which can be displayed in the header of the Mini App in the Telegram interface. |
| 21 | `MainButton` | field | BottomButton | 6.0 (BottomButton since 7.10) | An object for controlling the main button, which is displayed at the bottom of the Mini App in the Telegram interface. |
| 22 | `SecondaryButton` | field | BottomButton | 7.10 | An object for controlling the secondary button, which is displayed at the bottom of the Mini App in the Telegram interface. |
| 23 | `SettingsButton` | field | SettingsButton | 7.0 | An object for controlling the Settings item in the context menu of the Mini App in the Telegram interface. |
| 24 | `HapticFeedback` | field | HapticFeedback | 6.1 | An object for controlling haptic feedback. |
| 25 | `CloudStorage` | field | CloudStorage | 6.9 | An object for controlling cloud storage. |
| 26 | `BiometricManager` | field | BiometricManager | 7.2 | An object for controlling biometrics on the device. |
| 27 | `Accelerometer` | field | Accelerometer | 8.0 | An object for accessing accelerometer data on the device. |
| 28 | `DeviceOrientation` | field | DeviceOrientation | 8.0 | An object for accessing device orientation data on the device. |
| 29 | `Gyroscope` | field | Gyroscope | 8.0 | An object for accessing gyroscope data on the device. |
| 30 | `LocationManager` | field | LocationManager | 8.0 | An object for controlling location on the device. |
| 31 | `DeviceStorage` | field | DeviceStorage | 9.0 | An object for storing and retrieving data from the device's local storage. |
| 32 | `SecureStorage` | field | SecureStorage | 9.0 | An object for storing and retrieving data from the device's secure storage. |
| 33 | `Serverless` | field | Serverless | 10.x (NEW) | An object for calling the endpoints of the bot's Serverless project. |
| 34 | `isVersionAtLeast(version)` | method | Function | 6.1 | Returns true if the user's app supports a version of the Bot API that is equal to or higher than the version passed as the parameter. |
| 35 | `setHeaderColor(color)` | method | Function | 6.1+ | A method that sets the app header color in the #RRGGBB format. You can also use keywords bg_color and secondary_bg_color.Up to Bot API 6.9 You can … |
| 36 | `setBackgroundColor(color)` | method | Function | 6.1+ | A method that sets the app background color in the #RRGGBB format. You can also use keywords bg_color and secondary_bg_color. |
| 37 | `setBottomBarColor(color)` | method | Function | 7.10+ | A method that sets the app's bottom bar color in the #RRGGBB format. You can also use the keywords bg_color, secondary_bg_color, and … |
| 38 | `enableClosingConfirmation()` | method | Function | 6.2+ | A method that enables a confirmation dialog while the user is trying to close the Mini App. |
| 39 | `disableClosingConfirmation()` | method | Function | 6.2+ | A method that disables the confirmation dialog while the user is trying to close the Mini App. |
| 40 | `enableVerticalSwipes()` | method | Function | 7.7+ | A method that enables vertical swipes to close or minimize the Mini App. For user convenience, it is recommended to always enable swipes unless they … |
| 41 | `disableVerticalSwipes()` | method | Function | 7.7+ | A method that disables vertical swipes to close or minimize the Mini App. This method is useful if your Mini App uses swipe gestures that may … |
| 42 | `requestFullscreen()` | method | Function | 8.0+ | A method that requests opening the Mini App in fullscreen mode. Although the header is transparent in fullscreen mode, it is recommended that the … |
| 43 | `exitFullscreen()` | method | Function | 8.0+ | A method that requests exiting fullscreen mode. |
| 44 | `lockOrientation()` | method | Function | 8.0+ | A method that locks the Mini App’s orientation to its current mode (either portrait or landscape). Once locked, the orientation remains fixed, … |
| 45 | `unlockOrientation()` | method | Function | 8.0+ | A method that unlocks the Mini App’s orientation, allowing it to follow the device's rotation freely. Use this to restore automatic orientation … |
| 46 | `addToHomeScreen()` | method | Function | 8.0+ | A method that prompts the user to add the Mini App to the home screen. After successfully adding the icon, the homeScreenAdded event will be … |
| 47 | `checkHomeScreenStatus([callback])` | method | Function | 8.0+ | A method that checks if adding to the home screen is supported and if the Mini App has already been added. If an optional callback parameter is … |
| 48 | `onEvent(eventType, eventHandler)` | method | Function | 6.0 | A method that sets the app event handler. Check the list of available events. |
| 49 | `offEvent(eventType, eventHandler)` | method | Function | 6.0 | A method that deletes a previously set event handler. |
| 50 | `sendData(data)` | method | Function | 6.0 | A method used to send data to the bot. When this method is called, a service message is sent to the bot containing the data data of the length up to … |
| 51 | `switchInlineQuery(query[, choose_chat_types])` | method | Function | 6.7+ | A method that inserts the bot's username and the specified inline query in the current chat's input field. Query may be empty, in which case only the … |
| 52 | `openLink(url[, options])` | method | Function | 6.0 (options 6.4+) | A method that opens a link in an external browser. The Mini App will not be closed.Bot API 6.4+ If the optional options parameter is passed with the … |
| 53 | `openTelegramLink(url)` | method | Function | 6.1 | A method that opens a telegram link inside the Telegram app. The Mini App will not be closed after this method is called.Up to Bot API 7.0 The Mini … |
| 54 | `openInvoice(url[, callback])` | method | Function | 6.1+ | A method that opens an invoice using the link url. The Mini App will receive the event invoiceClosed when the invoice is closed. If an optional … |
| 55 | `shareToStory(media_url[, params])` | method | Function | 7.8+ | A method that opens the native story editor with the media specified in the media_url parameter as an HTTPS URL. An optional params argument of the … |
| 56 | `shareMessage(msg_id[, callback])` | method | Function | 8.0+ | A method that opens a dialog allowing the user to share a message provided by the bot. If an optional callback parameter is provided, the callback … |
| 57 | `setEmojiStatus(custom_emoji_id[, params, callback])` | method | Function | 8.0+ | A method that opens a dialog allowing the user to set the specified custom emoji as their status. An optional params argument of type … |
| 58 | `requestEmojiStatusAccess([callback])` | method | Function | 8.0+ | A method that shows a native popup requesting permission for the bot to manage user's emoji status. If an optional callback parameter was passed, the … |
| 59 | `downloadFile(params[, callback])` | method | Function | 8.0+ | A method that displays a native popup prompting the user to download a file specified by the params argument of type DownloadFileParams. If an … |
| 60 | `hideKeyboard()` | method | Function | 9.1+ | A method that hides the on-screen keyboard, if it is currently visible. Does nothing if the keyboard is not active. |
| 61 | `showPopup(params[, callback])` | method | Function | 6.2+ | A method that shows a native popup described by the params argument of the type PopupParams. The Mini App will receive the event popupClosed when the … |
| 62 | `showAlert(message[, callback])` | method | Function | 6.2+ | A method that shows message in a simple alert with a 'Close' button. If an optional callback parameter was passed, the callback function will be … |
| 63 | `showConfirm(message[, callback])` | method | Function | 6.2+ | A method that shows message in a simple confirmation window with 'OK' and 'Cancel' buttons. If an optional callback parameter was passed, the … |
| 64 | `showScanQrPopup(params[, callback])` | method | Function | 6.4+ | A method that shows a native popup for scanning a QR code described by the params argument of the type ScanQrPopupParams. The Mini App will receive … |
| 65 | `closeScanQrPopup()` | method | Function | 6.4+ | A method that closes the native popup for scanning a QR code opened with the showScanQrPopup method. Run it if you received valid data in the event … |
| 66 | `readTextFromClipboard([callback])` | method | Function | 6.4+ | A method that requests text from the clipboard. The Mini App will receive the event clipboardTextReceived. If an optional callback parameter was … |
| 67 | `requestWriteAccess([callback])` | method | Function | 6.9+ | A method that shows a native popup requesting permission for the bot to send messages to the user. If an optional callback parameter was passed, the … |
| 68 | `requestContact([callback])` | method | Function | 6.9+ | A method that shows a native popup prompting the user for their phone number. If an optional callback parameter was passed, the callback function … |
| 69 | `requestChat(req_id[, callback])` | method | Function | 9.6+ | A method that opens a dialog allowing the user to select an existing chat or create a new one. If an optional callback parameter is provided, the … |
| 70 | `ready()` | method | Function | 6.0 | A method that informs the Telegram app that the Mini App is ready to be displayed.It is recommended to call this method as early as possible, as soon … |
| 71 | `expand()` | method | Function | 6.0 | A method that expands the Mini App to the maximum available height. To find out if the Mini App is expanded to the maximum height, refer to the value … |
| 72 | `close()` | method | Function | 6.0 | A method that closes the Mini App. |

### 3.4 하위 객체 (멤버 87 = 13개 객체)

**BackButton** (5)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isVisible` | field | (as object) | Shows whether the button is visible. Set to false by default. |
| `onClick(callback)` | method | 6.1+ | A method that sets the button press event handler. An alias for Telegram.WebApp.onEvent('backButtonClicked', callback) |
| `offClick(callback)` | method | 6.1+ | A method that removes the button press event handler. An alias for Telegram.WebApp.offEvent('backButtonClicked', callback) |
| `show()` | method | 6.1+ | A method to make the button active and visible. |
| `hide()` | method | 6.1+ | A method to hide the button. |

**BottomButton** (20)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `type` | field | (as object) | Readonly. Type of the button. It can be either main for the main button or secondary for the secondary button. |
| `iconCustomEmojiId` | field | 9.5+ | Unique identifier of the custom emoji shown before the text of the button. |
| `text` | field | (as object) | Current button text. Set to Continue for the main button and Cancel for the secondary button by default. |
| `color` | field | (as object) | Current button color. Set to themeParams.button_color for the main button and themeParams.bottom_bar_bg_color for the secondary … |
| `textColor` | field | (as object) | Current button text color. Set to themeParams.button_text_color for the main button and themeParams.button_color for the … |
| `isVisible` | field | (as object) | Shows whether the button is visible. Set to false by default. |
| `isActive` | field | (as object) | Shows whether the button is active. Set to true by default. |
| `hasShineEffect` | field | 7.10+ | Shows whether the button has a shine effect. Set to false by default. |
| `position` | field | 7.10+ | Position of the secondary button. Not defined for the main button. It applies only if both the main and secondary buttons are … |
| `isProgressVisible` | field | (as object) | Readonly. Shows whether the button is displaying a loading indicator. |
| `setText(text)` | method | (as object) | A method to set the button text. |
| `onClick(callback)` | method | (as object) | A method that sets the button's press event handler. An alias for Telegram.WebApp.onEvent('mainButtonClicked', callback) |
| `offClick(callback)` | method | (as object) | A method that removes the button's press event handler. An alias for Telegram.WebApp.offEvent('mainButtonClicked', callback) |
| `show()` | method | (as object) | A method to make the button visible.Note that opening the Mini App from the attachment menu hides the main button until the user … |
| `hide()` | method | (as object) | A method to hide the button. |
| `enable()` | method | (as object) | A method to enable the button. |
| `disable()` | method | (as object) | A method to disable the button. |
| `showProgress(leaveActive)` | method | (as object) | A method to show a loading indicator on the button.It is recommended to display loading progress if the action tied to the button … |
| `hideProgress()` | method | (as object) | A method to hide the loading indicator. |
| `setParams(params)` | method | (as object) | A method to set the button parameters. The params parameter is an object containing one or several fields that need to be … |

**SettingsButton** (5)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isVisible` | field | (as object) | Shows whether the context menu item is visible. Set to false by default. |
| `onClick(callback)` | method | 7.0+ | A method that sets the press event handler for the Settings item in the context menu. An alias for … |
| `offClick(callback)` | method | 7.0+ | A method that removes the press event handler from the Settings item in the context menu. An alias for … |
| `show()` | method | 7.0+ | A method to make the Settings item in the context menu visible. |
| `hide()` | method | 7.0+ | A method to hide the Settings item in the context menu. |

**HapticFeedback** (3)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `impactOccurred(style)` | method | 6.1+ | A method tells that an impact occurred. The Telegram app may play the appropriate haptics based on style value passed. Style can … |
| `notificationOccurred(type)` | method | 6.1+ | A method tells that a task or action has succeeded, failed, or produced a warning. The Telegram app may play the appropriate … |
| `selectionChanged()` | method | 6.1+ | A method tells that the user has changed a selection. The Telegram app may play the appropriate haptics.Do not use this feedback … |

**CloudStorage** (6)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `setItem(key, value[, callback])` | method | 6.9+ | A method that stores a value in the cloud storage using the specified key. The key should contain 1-128 characters, only A-Z, … |
| `getItem(key, callback)` | method | 6.9+ | A method that receives a value from the cloud storage using the specified key. The key should contain 1-128 characters, only A-Z, … |
| `getItems(keys, callback)` | method | 6.9+ | A method that receives values from the cloud storage using the specified keys. The keys should contain 1-128 characters, only … |
| `removeItem(key[, callback])` | method | 6.9+ | A method that removes a value from the cloud storage using the specified key. The key should contain 1-128 characters, only A-Z, … |
| `removeItems(keys[, callback])` | method | 6.9+ | A method that removes values from the cloud storage using the specified keys. The keys should contain 1-128 characters, only A-Z, … |
| `getKeys(callback)` | method | 6.9+ | A method that receives the list of all keys stored in the cloud storage. In case of an error, the callback function will be … |

**BiometricManager** (12)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isInited` | field | (as object) | Shows whether biometrics object is initialized. |
| `isBiometricAvailable` | field | (as object) | Shows whether biometrics is available on the current device. |
| `biometricType` | field | (as object) | The type of biometrics currently available on the device. Can be one of these values:- finger, fingerprint-based biometrics,- … |
| `isAccessRequested` | field | (as object) | Shows whether permission to use biometrics has been requested. |
| `isAccessGranted` | field | (as object) | Shows whether permission to use biometrics has been granted. |
| `isBiometricTokenSaved` | field | (as object) | Shows whether the token is saved in secure storage on the device. |
| `deviceId` | field | (as object) | A unique device identifier that can be used to match the token to the device. |
| `init([callback])` | method | 7.2+ | A method that initializes the BiometricManager object. It should be called before the object's first use. If an optional callback … |
| `requestAccess(params[, callback])` | method | 7.2+ | A method that requests permission to use biometrics according to the params argument of type BiometricRequestAccessParams. If an … |
| `authenticate(params[, callback])` | method | 7.2+ | A method that authenticates the user using biometrics according to the params argument of type BiometricAuthenticateParams. If an … |
| `updateBiometricToken(token, [callback])` | method | 7.2+ | A method that updates the biometric token in secure storage on the device. To remove the token, pass an empty string. If an … |
| `openSettings()` | method | 7.2+ | A method that opens the biometric access settings for bots. Useful when you need to request biometrics access to users who … |

**Accelerometer** (6)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isStarted` | field | (as object) | Indicates whether accelerometer tracking is currently active. |
| `x` | field | (as object) | The current acceleration in the X-axis, measured in m/s². |
| `y` | field | (as object) | The current acceleration in the Y-axis, measured in m/s². |
| `z` | field | (as object) | The current acceleration in the Z-axis, measured in m/s². |
| `start(params[, callback])` | method | 8.0+ | Starts tracking accelerometer data using params of type AccelerometerStartParams. If an optional callback parameter is provided, … |
| `stop([callback])` | method | 8.0+ | Stops tracking accelerometer data. If an optional callback parameter is provided, the callback function will be called with a … |

**DeviceOrientation** (7)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isStarted` | field | (as object) | Indicates whether device orientation tracking is currently active. |
| `absolute` | field | (as object) | A boolean that indicates whether or not the device is providing orientation data in absolute values. |
| `alpha` | field | (as object) | The rotation around the Z-axis, measured in radians. |
| `beta` | field | (as object) | The rotation around the X-axis, measured in radians. |
| `gamma` | field | (as object) | The rotation around the Y-axis, measured in radians. |
| `start(params[, callback])` | method | 8.0+ | Starts tracking device orientation data using params of type DeviceOrientationStartParams. If an optional callback parameter is … |
| `stop([callback])` | method | 8.0+ | Stops tracking device orientation data. If an optional callback parameter is provided, the callback function will be called with … |

**Gyroscope** (6)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isStarted` | field | (as object) | Indicates whether gyroscope tracking is currently active. |
| `x` | field | (as object) | The current rotation rate around the X-axis, measured in rad/s. |
| `y` | field | (as object) | The current rotation rate around the Y-axis, measured in rad/s. |
| `z` | field | (as object) | The current rotation rate around the Z-axis, measured in rad/s. |
| `start(params[, callback])` | method | 8.0+ | Starts tracking gyroscope data using params of type GyroscopeStartParams. If an optional callback parameter is provided, the … |
| `stop([callback])` | method | 8.0+ | Stops tracking gyroscope data. If an optional callback parameter is provided, the callback function will be called with a boolean … |

**LocationManager** (7)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `isInited` | field | (as object) | Shows whether the LocationManager object has been initialized. |
| `isLocationAvailable` | field | (as object) | Shows whether location services are available on the current device. |
| `isAccessRequested` | field | (as object) | Shows whether permission to use location has been requested. |
| `isAccessGranted` | field | (as object) | Shows whether permission to use location has been granted. |
| `init([callback])` | method | 8.0+ | A method that initializes the LocationManager object. It should be called before the object's first use. If an optional callback … |
| `getLocation(callback)` | method | 8.0+ | A method that requests location data. The callback function will be called with null as the first argument if access to location … |
| `openSettings()` | method | 8.0+ | A method that opens the location access settings for bots. Useful when you need to request location access from users who haven't … |

**DeviceStorage** (4)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `setItem(key, value[, callback])` | method | 9.0+ | A method that stores a value in the device's local storage using the specified key. If an optional callback parameter was passed, … |
| `getItem(key, callback)` | method | 9.0+ | A method that receives a value from the device's local storage using the specified key. In case of an error, the callback … |
| `removeItem(key[, callback])` | method | 9.0+ | A method that removes a value from the device's local storage using the specified key. If an optional callback parameter was … |
| `clear([callback])` | method | 9.0+ | A method that clears all keys previously stored by the bot in the device's local storage. If an optional callback parameter was … |

**SecureStorage** (5)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `setItem(key, value[, callback])` | method | 9.0+ | A method that stores a value in the device's secure storage using the specified key. If an optional callback parameter was … |
| `getItem(key, callback)` | method | 9.0+ | A method that receives a value from the device's secure storage using the specified key. In case of an error, the callback … |
| `restoreItem(key[, callback])` | method | 9.0+ | Attempts to restore a key that previously existed on the current device. When called, the user will be asked for permission to … |
| `removeItem(key[, callback])` | method | 9.0+ | A method that removes a value from the device's secure storage using the specified key. If an optional callback parameter was … |
| `clear([callback])` | method | 9.0+ | A method that clears all keys previously stored by the bot in the device's secure storage. If an optional callback parameter was … |

**Serverless** (1)

| Member | Kind | Since | Notes |
|---|---|---|---|
| `call(name[, input][, callback])` | method | (as object) | A method that calls the endpoint with the specified name. The optional input parameter is a JSON-serializable object that is … |

`Serverless` 오류 객체 칸(4): `message`, `type`(`ENDPOINT_ERROR`, `UNAUTHORIZED` …), `status`, `parameters`. Serverless는 "Telegram Serverless"에 올린 미니앱이 봇의 서버 함수(endpoint)를 부르는 것 — 플랫폼이 initData를 먼저 검사한다. 변경 기록에 판 번호가 아직 없다(NEW).

### 3.5 이벤트 (44) — `WebApp.onEvent(이름, 함수)` / `offEvent`

| # | Event | Since | Handler gets |
|---|---|---|---|
| 1 | `activated` | 8.0+ | Occurs when the Mini App becomes active (e.g., opened from minimized state or selected among tabs).eventHandler … |
| 2 | `deactivated` | 8.0+ | Occurs when the Mini App becomes inactive (e.g., minimized or moved to an inactive tab).eventHandler receives no … |
| 3 | `themeChanged` | 6.0 (base) | Occurs whenever theme settings are changed in the user's Telegram app (including switching to night mode).eventHandler … |
| 4 | `viewportChanged` | 6.0 (base) | Occurs when the visible section of the Mini App is changed.eventHandler receives an object with the single field … |
| 5 | `safeAreaChanged` | 8.0+ | Occurs when the device's safe area insets change (e.g., due to orientation change or screen adjustments).eventHandler … |
| 6 | `contentSafeAreaChanged` | 8.0+ | Occurs when the safe area for content changes (e.g., due to orientation change or screen adjustments).eventHandler … |
| 7 | `mainButtonClicked` | 6.0 (base) | Occurs when the main button is pressed.eventHandler receives no parameters. |
| 8 | `secondaryButtonClicked` | 7.10+ | Occurs when the secondary button is pressed.eventHandler receives no parameters. |
| 9 | `backButtonClicked` | 6.1+ | Occurrs when the back button is pressed.eventHandler receives no parameters. |
| 10 | `settingsButtonClicked` | 6.1+ | Occurrs when the Settings item in context menu is pressed.eventHandler receives no parameters. |
| 11 | `invoiceClosed` | 6.1+ | Occurrs when the opened invoice is closed.eventHandler receives an object with the two fields: url – invoice link … |
| 12 | `popupClosed` | 6.2+ | Occurrs when the opened popup is closed.eventHandler receives an object with the single field button_id – the value of … |
| 13 | `qrTextReceived` | 6.4+ | Occurs when the QR code scanner catches a code with text data.eventHandler receives an object with the single field … |
| 14 | `scanQrPopupClosed` | 7.7+ | Occurs when the QR code scanner popup is closed by the user.eventHandler receives no parameters. |
| 15 | `clipboardTextReceived` | 6.4+ | Occurrs when the readTextFromClipboard method is called.eventHandler receives an object with the single field data … |
| 16 | `writeAccessRequested` | 6.9+ | Occurs when the write permission was requested.eventHandler receives an object with the single field status containing … |
| 17 | `contactRequested` | 6.9+ | Occurrs when the user's phone number was requested.eventHandler receives an object with the single field status … |
| 18 | `biometricManagerUpdated` | 7.2+ | Occurs whenever BiometricManager object is changed.eventHandler receives no parameters. |
| 19 | `biometricAuthRequested` | 7.2+ | Occurs whenever biometric authentication was requested.eventHandler receives an object with the field isAuthenticated … |
| 20 | `biometricTokenUpdated` | 7.2+ | Occurs whenever the biometric token was updated.eventHandler receives an object with the single field isUpdated, … |
| 21 | `fullscreenChanged` | 8.0+ | Occurs whenever the Mini App enters or exits fullscreen mode.eventHandler receives no parameters. The current … |
| 22 | `fullscreenFailed` | 8.0+ | Occurs if a request to enter fullscreen mode fails.eventHandler receives an object with the single field error, … |
| 23 | `homeScreenAdded` | 8.0+ | Occurs when the Mini App is successfully added to the home screen.eventHandler receives no parameters. |
| 24 | `homeScreenChecked` | 8.0+ | Occurs after checking the home screen status.eventHandler receives an object with the field status, which is a string … |
| 25 | `accelerometerStarted` | 8.0+ | Occurs when accelerometer tracking has started successfully.eventHandler receives no parameters. |
| 26 | `accelerometerStopped` | 8.0+ | Occurs when accelerometer tracking has stopped.eventHandler receives no parameters. |
| 27 | `accelerometerChanged` | 8.0+ | Occurs with the specified frequency after calling the start method, sending the current accelerometer data.eventHandler … |
| 28 | `accelerometerFailed` | 8.0+ | Occurs if a request to start accelerometer tracking fails.eventHandler receives an object with the single field error, … |
| 29 | `deviceOrientationStarted` | 8.0+ | Occurs when device orientation tracking has started successfully.eventHandler receives no parameters. |
| 30 | `deviceOrientationStopped` | 8.0+ | Occurs when device orientation tracking has stopped.eventHandler receives no parameters. |
| 31 | `deviceOrientationChanged` | 8.0+ | Occurs with the specified frequency after calling the start method, sending the current orientation data.eventHandler … |
| 32 | `deviceOrientationFailed` | 8.0+ | Occurs if a request to start device orientation tracking fails.eventHandler receives an object with the single field … |
| 33 | `gyroscopeStarted` | 8.0+ | Occurs when gyroscope tracking has started successfully.eventHandler receives no parameters. |
| 34 | `gyroscopeStopped` | 8.0+ | Occurs when gyroscope tracking has stopped.eventHandler receives no parameters. |
| 35 | `gyroscopeChanged` | 8.0+ | Occurs with the specified frequency after calling the start method, sending the current gyroscope data.eventHandler … |
| 36 | `gyroscopeFailed` | 8.0+ | Occurs if a request to start gyroscope tracking fails.eventHandler receives an object with the single field error, … |
| 37 | `locationManagerUpdated` | 8.0+ | Occurs whenever LocationManager object is changed.eventHandler receives no parameters. |
| 38 | `locationRequested` | 8.0+ | Occurs when location data is requested.eventHandler receives an object with the single field locationData of type … |
| 39 | `shareMessageSent` | 8.0+ | Occurs when the message is successfully shared by the user.eventHandler receives no parameters. |
| 40 | `shareMessageFailed` | 8.0+ | Occurs if sharing the message fails.eventHandler receives an object with the single field error, describing the reason … |
| 41 | `emojiStatusSet` | 8.0+ | Occurs when the emoji status is successfully set.eventHandler receives no parameters. |
| 42 | `emojiStatusFailed` | 8.0+ | Occurs if setting the emoji status fails.eventHandler receives an object with the single field error, describing the … |
| 43 | `emojiStatusAccessRequested` | 8.0+ | Occurs when the write permission was requested.eventHandler receives an object with the single field status containing … |
| 44 | `fileDownloadRequested` | 8.0+ | Occurs when the user responds to the file download request.eventHandler receives an object with the single field status … |

### 3.6 ThemeParams (15) 와 CSS 변수

| Key | CSS variable | Since |
|---|---|---|
| `bg_color` | `--tg-theme-bg-color` | 6.0 |
| `text_color` | `--tg-theme-text-color` | 6.0 |
| `hint_color` | `--tg-theme-hint-color` | 6.0 |
| `link_color` | `--tg-theme-link-color` | 6.0 |
| `button_color` | `--tg-theme-button-color` | 6.0 |
| `button_text_color` | `--tg-theme-button-text-color` | 6.0 |
| `secondary_bg_color` | `--tg-theme-secondary-bg-color` | 6.1 |
| `header_bg_color` | `--tg-theme-header-bg-color` | 7.0 |
| `bottom_bar_bg_color` | `--tg-theme-bottom-bar-bg-color` | 7.10 |
| `accent_text_color` | `--tg-theme-accent-text-color` | 7.0 |
| `section_bg_color` | `--tg-theme-section-bg-color` | 7.0 |
| `section_header_text_color` | `--tg-theme-section-header-text-color` | 7.0 |
| `section_separator_color` | `--tg-theme-section-separator-color` | 7.6 |
| `subtitle_text_color` | `--tg-theme-subtitle-text-color` | 7.0 |
| `destructive_text_color` | `--tg-theme-destructive-text-color` | 7.0 |

그 밖의 CSS 변수: `--tg-color-scheme`, `--tg-viewport-height`, `--tg-viewport-stable-height`, `--tg-safe-area-inset-{top,bottom,left,right}`, `--tg-content-safe-area-inset-{top,bottom,left,right}`.
우리 앱에서는 이 값을 `apps/ui/.../Theme.kt`(TreeColors/TreeExtra, 기준 `ThemeColors.java`·`night.attheme`)에서 채운다 — 키 이름은 텔레그램 클라이언트 소스에서 같은 색 키를 찾아 맞출 것(추측 금지).

### 3.7 데이터 형 (필드 79)

| Type | Fields |
|---|---|
| `WebAppInitData` (12) | `query_id`, `chat_join_request_query_id`, `user`, `receiver`, `chat`, `chat_type`, `chat_instance`, `start_param`, `can_send_after`, `auth_date`, `hash`, `signature` |
| `WebAppUser` (10) | `id`, `is_bot`, `first_name`, `last_name`, `username`, `language_code`, `is_premium`, `added_to_attachment_menu`, `allows_write_to_pm`, `photo_url` |
| `WebAppChat` (5) | `id`, `type`, `title`, `username`, `photo_url` |
| `StoryShareParams` (2) | `text`, `widget_link` |
| `StoryWidgetLink` (2) | `url`, `name` |
| `ScanQrPopupParams` (1) | `text` |
| `PopupParams` (3) | `title`, `message`, `buttons` |
| `PopupButton` (3) | `id`, `type`, `text` |
| `EmojiStatusParams` (1) | `duration` |
| `DownloadFileParams` (2) | `url`, `file_name` |
| `SafeAreaInset` (4) | `top`, `bottom`, `left`, `right` |
| `ContentSafeAreaInset` (4) | `top`, `bottom`, `left`, `right` |
| `BiometricRequestAccessParams` (1) | `reason` |
| `BiometricAuthenticateParams` (1) | `reason` |
| `AccelerometerStartParams` (1) | `refresh_rate` |
| `DeviceOrientationStartParams` (2) | `refresh_rate`, `need_absolute` |
| `GyroscopeStartParams` (1) | `refresh_rate` |
| `LocationData` (9) | `latitude`, `longitude`, `altitude`, `course`, `speed`, `horizontal_accuracy`, `vertical_accuracy`, `course_accuracy`, `speed_accuracy` |

`chat_type`: `sender`(링크 연 사람 자신과의 1:1) / `private` / `group` / `supergroup` / `channel`. `photo_url`: `.jpeg`/`.svg`, 8.0부터 모든 미니앱에 (사용자 프라이버시 설정 따름).

### 3.8 initData 검증

**① 봇 서버가 검증 (HMAC-SHA-256, "WebAppData")**
1. `initData`(쿼리 문자열)를 풀어 `hash`를 뺀 모든 `key=value`를 **키 알파벳 순**으로 정렬, `\n`(0x0A)으로 이어 data-check-string을 만든다.
2. `secret_key = HMAC_SHA256(key = "WebAppData", message = bot_token)` (문서 표기 `HMAC_SHA256(<bot_token>, "WebAppData")`는 (메시지, 키) 순서).
3. `hex(HMAC_SHA256(key = secret_key, message = data_check_string)) == hash` 이면 진짜.
4. `auth_date`가 오래됐으면 거절(재사용 방지). 복합 값(user 등)은 JSON 문자열.

**② 제3자가 검증 (Ed25519, 봇 토큰 없이, 8.0)**
1. data-check-string = `"<bot_id>:WebAppData"` + `\n` + (`hash`·`signature` 뺀) 모든 필드를 알파벳 순 `key=value`로 `\n` 연결.
2. `signature`(base64url)를 텔레그램 공개키로 Ed25519 검증.
   - 운영: `e7bf03a2fa4602af4580703d88dda5bb59f32ed8b02a56c187fe7d34caed242d`
   - 테스트: `40055058a4ee38156a06562e52eece92a771bcd8346a8c4615cb7376eddf72ec`
3. `auth_date`도 검사.

**`initDataUnsafe`는 절대 믿지 말 것**(문서 경고). `WebAppData.data`/`button_text`도 "나쁜 클라이언트가 아무 값이나 보낼 수 있음".

### 3.9 기타 문서 사항

- 디자인 지침: 모바일 우선 반응형, 기존 UI 흉내, 60fps, 접근성 라벨, 테마 색 실시간 반영, safe area 존중, 안드로이드 성능 등급 보고 효과 줄이기.
- 안드로이드 User-Agent 덧붙임: `Telegram-Android/{앱판} ({제조사} {모델}; Android {판}; SDK {sdk}; {LOW|AVERAGE|HIGH})`.
- 시험: 테스트 서버(별도 계정·봇), 디버그 모드(안드로이드 WebView 디버깅, iOS Safari, 데스크톱).
- 미니앱 스토어(검색의 Apps 탭), 프로필 미리보기 미디어(언어별).

### 3.10 미니앱과 엮인 Bot API (메서드 10, 형 12)

출처: https://core.telegram.org/bots/api

| 메서드 | 인자 | 결과 | 비고 |
|---|---|---|---|
| `answerWebAppQuery` | `web_app_query_id`, `result: InlineQueryResult` | `SentWebAppMessage{inline_message_id?}` | 사용자 이름으로 메시지 보내고 앱 닫음 |
| `setChatMenuButton` | `chat_id?`(없으면 기본), `menu_button?: MenuButton` | True | `MenuButtonCommands` / `MenuButtonWebApp{type, text, web_app}` / `MenuButtonDefault` |
| `getChatMenuButton` | `chat_id?` | MenuButton | |
| `savePreparedInlineMessage` | `user_id`, `result`, `allow_user_chats?`, `allow_bot_chats?`, `allow_group_chats?`, `allow_channel_chats?` | `PreparedInlineMessage{id, expiration_date}` | 앱에서 `shareMessage(id)` |
| `savePreparedKeyboardButton` | `user_id`, `button: KeyboardButton`(request_users / request_chat / request_managed_bot) | `PreparedKeyboardButton{id}` | 앱에서 `requestChat(id)` (9.6) |
| `sendChatJoinRequestWebApp` | `chat_join_request_query_id`, `web_app_url` | True | 10.1 |
| `answerChatJoinRequestQuery` | `chat_join_request_query_id`, `result: approve\|decline\|queue` | True | 10.1 |
| `answerInlineQuery` | … `button: InlineQueryResultsButton{text, web_app? \| start_parameter?}` | True | 인라인 모드 미니앱 |
| `setUserEmojiStatus` | `user_id`, `emoji_status_custom_emoji_id?`, `emoji_status_expiration_date?` | True | 앱의 `requestEmojiStatusAccess` 허락 뒤 |
| `answerCallbackQuery` | … `url` | True | 게임 열기 |

형: `WebAppInfo{url}`(HTTPS), `WebAppData{data, button_text}`, `Message.web_app_data`, `KeyboardButton.web_app`, `InlineKeyboardButton.web_app`(1:1만), `MenuButton*`(3), `SentWebAppMessage`, `PreparedInlineMessage`, `PreparedKeyboardButton`, `InlineQueryResultsButton`, `BotFullInfo.has_main_web_app`, `WriteAccessAllowed{from_request, web_app_name, from_attachment_menu, inviter}`.
💰 엮인 것: `openInvoice` ↔ `createInvoiceLink`, Stars 구독, 선물 (7절).

---

## 4. 숫자 세기 ("300" 맞추기)

출처: https://core.telegram.org/bots/api (메서드·형 셈), https://core.telegram.org/bots/webapps (표 셈), 2절 출처. 셈은 받은 HTML의 h4 제목·표 줄을 기계로 셌다.

| 무엇 | 개수 | 근거 |
|---|---|---|
| BotFather 관리 명령 | **29** (+ `/start` `/help` = **31**) | 2.8 표 (문서 22 + /help 7) |
| Bot API 메서드 | **194** | api 페이지 h4 중 소문자로 시작하는 이름 전부 (Bot API 10.5, 2026-11-22). `docs/PARITY.md` 13절 194와 같음. 그중 우리 것 **39** (전에는 8) |
| └ 구역별 | 업데이트 받기 4 · 일반 138 · 메시지 고치기 21 · 스티커 16 · 리치 메시지 2 · 인라인 1 · 결제 8 · 패스포트 1 · 게임 3 | |
| Bot API 형(type) | 424 (Available types 259 + 각 절의 형) | 같은 방식으로 셈 |
| WebApp 최상위 멤버 | **72** (필드 33 + 메서드 39) | 3.3 |
| WebApp 하위 객체 멤버 | **87** (BackButton 5, BottomButton 20, SettingsButton 5, HapticFeedback 3, CloudStorage 6, BiometricManager 12, Accelerometer 6, DeviceOrientation 7, Gyroscope 6, LocationManager 7, DeviceStorage 4, SecureStorage 5, Serverless 1) | 3.4 |
| WebApp 이벤트 | **44** | 3.5 |
| **WebApp JS 전체 (필드+메서드+이벤트)** | **203** = 72 + 87 + 44 | |
| WebApp 데이터 형 필드 | 79 (+ ThemeParams 포함, Serverless 오류 4 별도) | 3.6–3.7 |
| 띄우는 방법 | 8 | 3.1 |

**"300"에 가장 가까운 조합:** BotFather 31 + Bot API 194 + WebApp 최상위 72 = **297**.
다른 조합: BotFather 31 + WebApp JS 전체 203 = 234 · BotFather 29 + Bot API 194 + 이벤트 44 = 267 · WebApp JS 전체 203 + 데이터 형 79 = 282 (+ 오류 4 = 286).

---

## 5. 차이표: 우리 vs 텔레그램

출처: 1절의 우리 파일 + 2·3절의 공식 문서.

✅ 있음 · 🟡 일부 · 🔴 없음 · ⛔ 만들지 않음(규칙) · 💰 정원 결정 필요

### 5.1 BotFather 명령·메뉴

| 항목 | 상태 | 메모 |
|---|---|---|
| `/newbot` | ✅ | 이름 → 아이디 두 단계 (2026-11-29). 아이디 규칙·토큰 한 번 보여 주기. 주인당 20개 |
| `/mybots` 버튼 메뉴 | ✅ | 인라인 버튼, 같은 메시지 고치기: API Token / Edit Bot / Bot Settings / Payments / Transfer Ownership / Delete Bot / « Back (2.6). 버튼 모양은 기준 소스 값 (`ChatMessageBotButtons.java:75-157`) |
| `/token` | ✅ | 새로 만들고 옛 것 즉시 무효 (문서와 같음). "지금 토큰 다시 보기"는 서버가 HMAC만 갖고 있어 **일부러 안 함** (API Token 메뉴에서 안내) |
| `/revoke` | ✅ | |
| `/setname` | ✅ | 서버 `name` 0–64자 |
| `/setdescription` | ✅ | 512자 같음. 소개 그림(Edit Description Picture) ✅ 메뉴. 언어별 🔴 |
| `/setabouttext` | ✅ | 서버 `about` 0–120자 |
| `/setuserpic` | ✅ | 사진 → 암호화 첨부 업로드, 참조를 공개 프로필에 (`/empty` 빼기). 첨부 보관 기간이 지나면 사진도 사라짐 (스티커 팩과 같음) |
| `/setcommands` | ✅ | `명령 - 설명`과 `/명령 설명` 둘 다, `/empty` 비우기. 범위(scope 7종)·언어별 🔴 |
| `/deletebot` | ✅ | 확인 문장 그대로 치기 ("네, 정말 확실해요." / "Yes, I am totally sure.") |
| `/setdomain` | 🟡 | 저장 ✅ (서버 `domain`). 로그인 위젯 자체는 없음 |
| `/setinline` | ✅ | 자리표시 글 → 켜기, `/empty` → 끄기. 입력창에 "@봇 " 치면 자리표시 글이 이어서 보이고, 질의는 봇에게만 끝단 암호화로 감(`bot_kit.rs` `inline_query`), 결과는 입력창 위 목록(`BotKeyboards.kt` `InlineResultsPanel`) |
| `/setinlinegeo` | ✅ | 켠 봇에는 사람이 허락한 위치가 질의와 함께 감(`inline_query` location) |
| `/setinlinefeedback` | ✅ | 0/1/10/100/1000 = N번에 1번 `chosen_inline_result` |
| `/setjoingroups` | ✅ | 켜기/끄기 버튼 + 지금 상태 |
| `/setprivacy` | ✅ | 켜기/끄기 버튼 + 지금 상태 |
| `/setmenubutton` | 🟡 | URL → 버튼 글 저장 ✅ (`menu_button`, Bot API MenuButton 형). 미니앱 화면이 없어 아직 열리지 않음 |
| `/setattach` | ✅ | 켜기/끄기 (서버 settings `attach_menu`, 메인 미니앱이 있어야 함). 켜면 그 봇과 대화하는 사람의 첨부 메뉴 끝에 봇 타일 → 그 대화에서 미니앱(`attach`, 답은 그 대화로). 기준 앱은 사람이 "메뉴에 추가"를 따로 함 — 우리는 봇과 대화한 사람에게 보임 (W-miniapp) |
| `/newapp` `/myapps` `/listapps` `/editapp` `/deleteapp` | 🟡 | 제목 → 설명 → 사진 → GIF(`/empty`) → URL → 짧은 이름(3–30) → 직접 링크 `tree://app/<봇>/<짧은이름>` ✅, 고치기 메뉴·지우기 ✅. 링크를 여는 미니앱 화면 🔴 |
| 메인 미니앱·스플래시 화면 | 🟡 | Configure Mini App 메뉴: URL·열림 모드(전체/반/전체 화면) 저장 ✅. 스플래시 아이콘·색은 서버만 ✅(화면 없음) |
| `/newgame` `/mygames` `/listgames` `/editgame` `/deletegame` | ✅ | 만들기·고치기·지우기, `sendGame`·Play 버튼(→ `answerCallbackQuery url`, 미니앱 화면 전까지 시스템 브라우저)·점수(`setGameScore`, "X님이 게임에서 N점" 줄)·`getGameHighScores` |
| `/cancel` `/help` `/start` | ✅ | `/help`는 기준 순서 묶음(봇 / 봇 고치기 / 봇 설정 / 미니앱 / 게임) + 우리 것 맨 아래. `/cancel`은 하던 명령 이름을 말함 |
| Transfer Ownership | ✅ | 이 봇과 대화한 사람만(서버 확인), 확인 문장, 토큰 끊김 (`POST /v1/bots/{id}/transfer`) |
| Group/Channel Admin Rights (기본 관리자 권한) | 🟡 | 메뉴에서 권한 켜고 끄기 ✅ 저장 (`admin_rights_groups/channels`). 봇을 관리자로 넣을 때 미리 채우기 🔴 |
| Payments (대행사 토큰) | ⛔💰 | `bot.payments` 영구 잠김 |
| Bot Management Mode (관리 봇) | 🔴 | **BotFather 자체가 이 역할** — 3자 관리 봇 허용은 정원 결정 |
| Guest Mode | 🔴 | E2E에서 "멤버 아닌 봇이 언급 받기"는 그 메시지를 봇에게 따로 암호화해 보내야 함 → 설계 필요 |
| Bot-to-Bot | 🔴 | |
| Secretary(Business) Mode | ⛔ | 사람 계정을 봇이 대신 읽기 → 끝단 암호화 원칙과 충돌, 정원 결정 |
| 1:1 주제(Threaded) | 🔴 | |
| Paid Broadcast | ⛔💰 | |
| Status alerts | 🔴 | 서버가 응답률을 보려면 메타데이터 필요 → 게이트웨이 쪽에서 자체 통계로 |
| (우리만) `/setdirectory`, 스티커 팩 명령 | ✅ | 텔레그램은 스티커를 @Stickers 봇이 맡음. BotFather에 둘지 따로 "스티커" 봇으로 뺄지 정원 결정 (디자인 규칙 1: 기준 앱과 똑같이) |

### 5.2 미니앱

2026-11-29 W-miniapp. 코드: 서버 `crates/tree-server/src/webapp.rs` + `migrations/0040_webapp.sql`, 엔진 `crates/tree-client/src/webapp.rs`,
게이트웨이 `crates/tree-bot-gateway/src/webapp.rs`, FFI `crates/tree-ffi/src/webapp.rs`, 다리 `apps/shared/.../webapp/WebAppBridge.kt` + 페이지 쪽
`apps/ui/src/main/resources/webapp/bridge.js`, 시트 `apps/ui/.../MiniAppSheet.kt`·`MiniAppLaunch.kt`, PC WebView `apps/desktop/.../MiniAppWebView.kt`(JavaFX),
안드로이드 `apps/android/.../AndroidMiniApp.kt`(android.webkit + androidx.webkit, **여기서 컴파일 못 함 — SDK 없음**).
테스트: `crates/tree-bot-gateway/tests/webapp.rs`(끝단까지), `tree-server` `webapp::tests`(initData 서명 시험값, Node.js로 따로 검증),
PC `WebAppBridgeTest`(이벤트 처리), `MiniAppShotsTest`(JavaFX가 진짜 페이지를 띄워 다리로 대화 + 시트 스크린샷 낮/밤).

| 항목 | 상태 | 메모 |
|---|---|---|
| 미니앱 화면(WebView, 머리줄·닫기/뒤로·접기·⋯ 메뉴·아래 버튼) | ✅ | 기준 `BotWebViewAttachedSheet.java:1073-1088`(메뉴 순서: 봇 열기·설정·새로고침·홈 화면에 추가·공유·이용 약관·개인정보·신고), `BotButtons.java:178-217`(44dp·모서리 9·위아래 7·옆 8·사이 10). 첫 실행 확인 창(`strings.xml:7391-7392`). 페이지 위 대화상자는 앱이 그림 |
| 띄우기 8가지 (3.1) | ✅ 8/8 | 메뉴 버튼(입력창 왼쪽 알약, `BotCommandsMenuView.java`), web_app 인라인 버튼(`BotKeyboards.kt` `BotInlineButtons` → 시트), 답장 키보드 web_app 단추(`keyboard`, sendData가 그 대화로), 인라인 모드 결과 위 web_app 단추(`inline_mode`, switchInlineQuery로 입력창에 돌아감), 직접 링크 `tree://app/<봇>/<짧은이름>[?startapp=]`, 메인 미니앱(프로필 "Open App", `tree://app/<봇>`), 첨부 메뉴(`/setattach`), 가입 요청(sendChatJoinRequestWebApp). 게임 URL(answerCallbackQuery `url`)도 같은 시트(서명 없는 페이지) |
| `WebApp` 최상위 72 / 하위 87 / 이벤트 44 | ✅ 203/203 (1개 ⛔) | 우리 스크립트 `bridge.js`가 전부 구현, 기준 클라이언트 이벤트 이름·형식 그대로(`BotWebViewContainer.java:1575-3205`). ⛔ `openInvoice`(바로 `failed`). `shareToStory`: 그림을 받아(https, 20MB) 스토리 편집기(`stories.rs`)에 글과 함께 넣음, 시트는 접힘 — 동영상·링크 위젯은 아직(링크는 글 끝에). `requestContact`: 전화번호가 없어 **연락처 카드**를 봇에게. `Serverless.call`: **봇 주인 서버**의 `<미니앱 출처>/serverless/<이름>`에 앱이 POST(`{"input"}`, 헤더 `X-Secretgram-Init-Data`로 서명된 initData — 봇 서버가 검증), 답 `{"result"}` 또는 `{"error"}` (우리 규칙, 텔레그램 호스팅 상품 아님) |
| ThemeParams 15 + CSS 변수 | ✅ | `BotWebViewSheet.java:1340-1371` makeThemeParams 그대로(대화상자 배경 위 섞기), 값은 `ThemeColors.java`/`night.attheme` (`WebAppTheme.kt`). CSS `--tg-theme-*`, `--tg-viewport-*`, `--tg-safe-area-*` |
| initData 서명 (Ed25519 `signature`) | ✅ | 서버 **자기 키**(`server_secrets.webapp`)로 서명, 공개키 `GET /v1/webapp/key`. 봇 토큰 안 씀 → `hash` 없음(7.3 (가)). 서명 칸: user.id(계정), 서버가 확인한 username·is_premium·allows_write_to_pm, auth_date, query_id, chat_type, chat_instance, start_param |
| query_id | ✅ | (봇, 사용자, 기기, chat_instance)에 묶음, 한 번만 답, 24시간 |
| 관련 Bot API 10개 | ✅ 10/10 | answerWebAppQuery, setChatMenuButton, getChatMenuButton, savePreparedInlineMessage, savePreparedKeyboardButton, sendChatJoinRequestWebApp, answerChatJoinRequestQuery, setUserEmojiStatus (W-miniapp), answerInlineQuery `button.web_app`·answerCallbackQuery `url` (W-bots 엔진 + W-miniapp 시트) |
| CloudStorage / DeviceStorage / SecureStorage | ✅ | Cloud: 서버엔 열쇠 HMAC + AES-256-GCM 봉인값만(열쇠는 내 기기들끼리 동기화), 1024개·4096자. Device/Secure: 기기 암호화 프로필 안, 봇마다 따로(5MB, 보안 10개, `BotStorage.java:270,283`) |
| `openInvoice`, Stars | ⛔💰 | 7.5 |
### 5.3 Bot API 전체 (`docs/PARITY.md` 13절과 같은 묶음)

| 묶음 | 우리 / 텔레그램 | 메모 |
|---|---|---|
| 메시지·미디어 (업데이트 받기 포함) | 39 / 56 | W-botapi 20 + 파일 8·getFile·전달/복사 4·sendVenue·sendContact·sendDice·getUserProfilePhotos·editMessageCaption·editMessageReplyMarkup. 남은 것: sendLivePhoto, sendMessageDraft·ephemeral 5·rich 2(10.x), editMessageMedia, deleteMessageReaction 2, getUserProfileAudios, setUserEmojiStatus, getUserPersonalChatMessages; sendChecklist·editMessageChecklist는 비즈니스(⛔) |
| 연결 | 2 / 2 | logOut, close |
| 인라인·미니앱 | 1 / 11 | answerInlineQuery. 나머지는 미니앱 작업 |
| 대화 관리 (메뉴 버튼 포함) | 23 / 28 | 남은 것: setChatMemberTag, ban/unbanChatSenderChat, answerChatJoinRequestQuery, getChatShareThemeBackdrops |
| 스티커 | 16 / 19 | 남은 것: setChatStickerSet, deleteChatStickerSet; setStickerMaskPosition은 거절(마스크 없음) |
| 주제 | 12 / 12 | |
| 봇 자신 | 14 / 18 | 관리 봇 4개는 안 만듦(사람만 봇을 만듦) |
| 스토리 | 0 / 4 | |
| 게임 | 3 / 3 | sendGame, setGameScore, getGameHighScores (전에는 💰 묶음에 있었음 — 돈 아님) |
| 💰/범위 밖 (결제·선물·비즈니스·인증·패스포트) | ⛔ 0 / 41 | |
| **합계** | **110 / 194** | |

---|---|---|
| 메시지·미디어 (업데이트 받기 포함) | 20 / 56 | getUpdates, setWebhook, deleteWebhook, getWebhookInfo, getMe, sendMessage(일부 인자), answerCallbackQuery, editMessageText, deleteMessage, deleteMessages, sendChatAction, pinChatMessage, unpinChatMessage, unpinAllChatMessages, sendPoll, stopPoll, sendLocation, editMessageLiveLocation, stopMessageLiveLocation, setMessageReaction |
| 연결 | 2 / 2 | logOut, close |
| 인라인·미니앱 | 0 / 11 | |
| 대화 관리 (메뉴 버튼 포함) | 3 / 28 | leaveChat, setChatMenuButton, getChatMenuButton |
| 스티커 | 0 / 19 | |
| 주제 | 0 / 12 | |
| 봇 자신 (setMy*, getMy*, setMySettings, 관리 봇) | 14 / 18 | setMySettings, setMyCommands, deleteMyCommands, getMyCommands, setMyName, getMyName, setMyDescription, getMyDescription, setMyShortDescription, getMyShortDescription, setMyProfilePhoto, removeMyProfilePhoto, setMyDefaultAdministratorRights, getMyDefaultAdministratorRights (관리 봇 4개는 안 만듦: 사람만 봇을 만듦) |
| 스토리 | 0 / 4 | |
| 💰/범위 밖 (결제·선물·비즈니스·인증·패스포트·게임) | ⛔ 0 / 44 | |
| **합계** | **39 / 194** | |

---

## 6. BotFather 사양 (만들 것)

### 6.1 이름·정체

- 표시 이름 "BotFather"(en "BotFather"), 아이디 `@BotFather` — 일반 규칙(`bot`으로 끝남)의 예외인 **시스템 계정**. 서버 예약어(`bots.rs:168`)에 이미 `botfather`·`botfather`·`gardener` 들어감. 파란 인증 표시 유지.
- 지금처럼 **기기 안에서 도는 대화**를 유지 (BotFather가 보는 것은 서버에 가지 않음). 토큰은 기기에서만 보여 줌.

### 6.2 명령 (텔레그램과 **같은 이름·같은 순서·같은 단계**)

2절 표 그대로. 우리 쪽 결정:

| 명령 | 우리 동작 |
|---|---|
| `/newbot` | ① 이름(≤64) ② 아이디 (지금 규칙) → 작업증명 → 토큰. 문구는 BotFather 흐름과 같은 순서, 우리 말투 |
| `/mybots` | 2.6 메뉴를 인라인 버튼(같은 메시지 고치기)으로. Payments 버튼은 보이되 "만들지 않음(규칙 5)" 안내 |
| `/token` | 지금처럼 "새로 만들기"만. API Token 메뉴에서 "지금 토큰 보기" 대신 "이 기기에 저장된 것이 없으면 새로 만들기" 안내 |
| `/setname` `/setabouttext` `/setuserpic` | 서버 `PUT /v1/bots/{id}/profile`에 `name`(≤64), `about`(≤120), 사진 추가 (평문·공개) |
| `/setcommands` | `명령 - 설명`과 `/명령 설명` 둘 다 받기, `/empty` 지원 |
| `/setinline` | 켜기 + 자리표시 글 묻기 |
| `/setinlinegeo`, `/setinlinefeedback` | 기능 키 추가 (`bot.inline_geo`, 피드백 비율 0/1/10/100/1000) |
| `/setmenubutton` | URL(HTTPS) + 글 → 서버에 기본 메뉴 버튼 저장. 사람별은 `setChatMenuButton` |
| `/newapp` … `/deleteapp` | 제목·설명·사진 640×360·GIF(`/empty`)·URL·짧은 이름 → 직접 링크 `https://<우리 링크 도메인>/<봇>/<짧은이름>` |
| Configure Mini App | 메인 미니앱 URL, 스플래시 아이콘·색, 기본 높이 |
| Transfer Ownership | 봇과 대화한 사람만, 두 번 확인. 토큰도 새로(옛 주인 게이트웨이 끊김) |
| `/setdomain`, `/setattach`, 게임 | 뒤로 |
| 스티커 팩 명령 | 기준 앱처럼 따로 둘지 정원 결정 (5.1 마지막 줄) |

같은 설정은 Bot API `setMySettings`/`setMy*`로도 바뀌어야 하므로 서버가 **한 곳**에 저장하고 BotFather와 게이트웨이가 같이 쓴다.

### 6.3 미니앱 구현 순서

1. 화면: 기준 앱의 미니앱 시트(머리줄 색, 닫기/뒤로, ⋯ 메뉴, 아래 MainButton/SecondaryButton). 기준 소스의 해당 화면과 대조(CLAUDE.md 디자인 규칙 1).
2. 다리(bridge): 기준 앱이 쓰는 이벤트 이름(`web_app_ready`, `web_app_expand`, `web_app_close` 등은 텔레그램 클라이언트 소스에서 확인 — 이 문서엔 없음)과 같은 형식으로 받아 `telegram-web-app.js`를 그대로 쓸 수 있게.
3. 1차 멤버: `initData`/`initDataUnsafe`, `version`, `platform`, `colorScheme`, `themeParams`, `isExpanded`, `viewport*`, `ready`, `expand`, `close`, `MainButton`, `SecondaryButton`, `BackButton`, `SettingsButton`, `setHeaderColor`/`setBackgroundColor`/`setBottomBarColor`, `showPopup`/`showAlert`/`showConfirm`, `HapticFeedback`, `sendData`, `openLink`, `openTelegramLink`, `isVersionAtLeast`, `onEvent`/`offEvent`, safe area, 이벤트 `themeChanged`·`viewportChanged`·`*ButtonClicked`·`popupClosed`.
4. 2차: `switchInlineQuery`, `shareMessage`+`savePreparedInlineMessage`, `requestWriteAccess`, `requestChat`, `CloudStorage`, `DeviceStorage`, `SecureStorage`, `showScanQrPopup`, `readTextFromClipboard`, `downloadFile`, 전체 화면·방향, 홈 화면, `BiometricManager`, `LocationManager`, 센서.
5. 안 함 또는 결정 필요: `openInvoice`(💰), `setEmojiStatus`/`requestEmojiStatusAccess`(이모지 상태 기능이 먼저), `requestContact`(우리는 전화번호 없음 → ⛔ 또는 "프로필 카드 공유"로 바꿀지 결정), `shareToStory`(스토리 🔴), `Serverless`(텔레그램 호스팅 상품).
6. `version`은 우리가 실제로 다 구현한 판까지만 올린다 (앱들이 `isVersionAtLeast`로 기능 확인).

---

## 7. 보안 요구 (Secretgram)

출처: https://core.telegram.org/bots/webapps (Validating data, 사용자 동작 규정), https://core.telegram.org/bots/features#privacy-mode , `crates/tree-server/src/bots.rs` 머리 주석, `docs/THREAT_MODEL.md`, CLAUDE.md 규칙 1·5·8, RFC 9420 (MLS exporter).

### 7.1 전제

- 1:1·그룹·채널은 MLS 끝단 암호화. 봇은 게이트웨이 기기 하나로 MLS 멤버가 되어 **자기에게 온 것만** 본다(프라이버시 모드, 1:1, 자기가 든 그룹). 서버는 봇 메시지에 봇 계정 id를 붙여 사칭을 막는다 (`bots.rs` 머리 주석).
- 미니앱은 **남의 웹 페이지**다. 봇 주인 서버에서 오고, 우리가 검사할 수 없다. 봇과 같은 수준(또는 그 이하)의 신뢰만 준다.

### 7.2 격리 (반드시)

1. 별도 WebView, 가능하면 별도 프로세스. 앱의 키 저장소(MLS 상태, 기기 서명키, 복구키, 세션 토큰, SQLCipher 키), 대화 기록, 연락처, 다른 봇 데이터에 **닿는 길이 없어야** 한다. 다리는 3.3의 메서드만 열고, 각 메서드는 앱 쪽에서 인자 검사.
2. WebView 설정: 파일·content URL 접근 끔, `file://` 교차 접근 끔, HTTPS만 (http는 로컬 개발만), 혼합 콘텐츠 막기, 쿠키·저장소는 **봇마다 분리**, 앱 내부 스킴(우리 딥링크)은 `openTelegramLink` 대응 메서드로만 + 위험한 것은 확인 창.
3. 다리는 최상위 프레임 + 그 봇의 출처(origin)에서 온 호출만 받는다. iframe 안 제3자 스크립트가 다리를 못 쓰게.
4. 사용자 동작이 있어야 하는 것(문서 규정): `openLink`, `readTextFromClipboard`, `requestFullscreen` 등 — 앱이 실제 탭 직후인지 확인.
5. 권한 창은 **앱이 그린 네이티브 창**으로 (카메라·위치·클립보드·연락처·쓰기 권한·생체). 미니앱이 흉내 낼 수 없게 머리줄에 봇 이름·인증 표시.
6. 처음 열 때 "이 앱은 당신의 이름·아이디를 받습니다" 확인 (텔레그램도 첫 실행 확인 창이 있음 — 기준 앱 화면에서 문구 확인).
7. `SecureStorage`/`BiometricManager`는 안드로이드 Keystore·iOS Keychain의 **봇별 이름공간**. 앱 자체 키와 절대 같은 키 별칭 공간을 쓰지 않음.

### 7.3 initData 서명 — 우리 방식

- 텔레그램 방식 ①은 **서버가 봇 토큰을 알아야** 서명할 수 있다. 우리 서버는 토큰의 HMAC만 보관한다. 방법 두 가지 (정원·보안 검토 결정):
  - (가) **Ed25519 `signature`만 1차로**: 서버 서명키(표준 Ed25519, 이미 `ed25519_dalek` 씀)로 `"<bot_id>:WebAppData\n…"` 서명. 봇·제3자는 우리 공개키로 검증. 새 암호 없음(규칙 1).
  - (나) 호환을 위해 `hash`도: 서버가 **토큰을 만드는 순간**(`new_token`) `HMAC_SHA256(key="WebAppData", msg=token)`을 계산해 따로 보관(토큰 자체는 여전히 안 보관). 회전·끊기 때 같이 바꿈. 대가: DB가 새면 initData 위조는 되지만 봇 조종은 안 됨. 기존 텔레그램 라이브러리가 바로 동작.
- 서버가 서명하면 서버가 "누가 언제 어느 봇 앱을 열었나"를 알게 된다 → 메타데이터. 서명하는 칸을 최소로: `user.id`, `auth_date`, `query_id`, `chat_type`, `chat_instance`, `start_param`. 표시 이름·사진은 서버가 모르면(끝단 암호화 프로필) 서명에서 빼거나 "사용자 동의 + 클라이언트가 넣은 값"으로 따로 표시.
- `chat_instance`는 MLS 그룹 id를 드러내면 안 됨 → 그 대화의 **MLS exporter**(RFC 9420 표준 기능)로 `(봇 id)`에 묶인 값을 뽑아 쓰면 같은 대화 멤버끼리 같고 서버·봇은 그룹을 못 알아냄 (구현 전 보안 검토).
- `query_id`는 (봇, 사용자, 기기, 대화)에 묶고 한 번만, 짧은 만료.

### 7.4 메시지가 끝단 암호화를 지나는 방법

- `answerWebAppQuery`/첨부 메뉴: 텔레그램은 서버가 사용자 이름으로 대화에 넣지만, 우리 서버는 대화 키가 없다 → 봇의 결과를 **사용자 기기로** 돌려보내고, 사용자 기기가 MLS로 "via @봇" 표시를 달아 보낸다. 보내기 전 미리보기는 정원 결정(텔레그램은 바로 보냄).
- `sendData`: 사용자 기기가 봇과의 1:1 MLS 대화로 `web_app_data` 서비스 메시지를 보낸다.
- 인라인 질의·게스트 질의: 질의 글은 봇에게만 암호화해 보내야 서버가 못 본다 (지금 인라인 자체가 없음 → 설계 필요).
- `CloudStorage`: 서버 보관이면 사용자·봇 단위 불투명 덩어리로. 어차피 미니앱(제3자)이 평문을 다루므로 서버가 읽지 못하게 하는 건 "서버 운영자 대비"일 뿐임을 명시.
- 미니앱 페이지 자체(그 봇 서버)는 사용자 IP·기기 정보를 본다 → 첫 실행 확인 창에 적기. User-Agent 덧붙임(3.9)은 기준 앱과 같게 할지 정원 결정(지문 채취 위험).

### 7.5 돈 — 정원 결정 필요 (변호사 확인 필요)

규칙 5: "포인트는 사람 사이로 안 옮김, 봇은 포인트를 내주지 않음". 서버는 `bot.pay_out_points`·`bot.payments`·`bot.tips`를 영구 잠금.
충돌하는 것: `/mybots → Payments`, `sendInvoice`, `createInvoiceLink`, `answerShippingQuery`, `answerPreCheckoutQuery`, `getMyStarBalance`, `getStarTransactions`, `refundStarPayment`, `editUserStarSubscription`, `sendPaidMedia`, 구독 초대 링크, 선물·Stars 전송·변환, 비즈니스 Stars, Paid Broadcast, 미니앱 `openInvoice`·`invoiceClosed`, `pay` 버튼, 미니앱 스토어 노출 조건("Stars 결제 받기").
→ 전부 ⛔로 두고, 열려면 정원이 규칙을 바꾸고 변호사 확인 후. 미니앱이 **자기 사이트에서** 따로 결제하는 것은 우리가 막을 수 없음 → 스토어 정책(구글 플레이·앱스토어의 디지털 상품 결제 규정) **변호사 확인 필요**.

### 7.4a 구현된 방식 (2026-11-29 W-miniapp)

- answerWebAppQuery: 사용자 기기가 실행 때마다 X25519 키를 만들어 공개키를 서버에 맡김 → 게이트웨이가 결과를 그 키로 **HPKE**(RFC 9180, base, X25519/HKDF-SHA256/ChaCha20-Poly1305, hpke-rs) 봉인 → 서버는 봉인된 바이트만 보관 → 사용자 기기가 열어서 MLS로 "via @봇" 메시지(`WebAppMsg::ViaText`)를 보냄. savePreparedInlineMessage도 그 사람의 최근 실행 키로 봉인.
- sendData: 봇과의 1:1 MLS 대화로 `WebAppMsg::Data` → 게이트웨이가 `message.web_app_data` 업데이트로. requestChat 결과는 `users_shared`/`chat_shared`.
- setUserEmojiStatus: 서버가 허락(requestEmojiStatusAccess) 확인 → 봇이 1:1 MLS로 요청 → 사용자 기기가 자기도 허락 기록이 있을 때만 적용.
- chat_instance: SHA-256(그룹 id, 봇 계정)의 앞 16바이트. MLS exporter는 세대(epoch)마다 바뀌어 못 씀. 서버는 그룹 id를 알아서 계산 가능, 대화 밖 봇은 못 함 — **보안 검토 필요**.

### 7.7 PC WebView 선택 (근거)

| 후보 | 크기(Linux) | 다리 | 이 컨테이너에서 |
|---|---|---|---|
| **JavaFX WebView (WebKit) 21.0.5** | jar 약 52MB (web 43MB + graphics 4.7 + controls 2.6 + media 1.5 + base 0.75 + swing 0.09) | `JSObject.setMember` + `executeScript` | 빌드·실행됨(Monocle 헤드리스로 테스트) |
| JCEF/KCEF (Chromium) | 실행 때 CEF 내려받기 ~100MB 압축, 풀면 ~300MB | `CefMessageRouter` | 안 해 봄(크기) |
| 시스템 브라우저 + 로컬 다리 | 0 | 로컬 서버/웹소켓 | 앱이 그리는 대화상자·머리줄·격리를 못 지킴 |

→ **JavaFX**. Compose에는 `SwingPanel` + `JFXPanel`로 붙이고, 앱 대화상자가 위에 뜰 땐 페이지 스냅샷을 대신 보여 줌(무거운 Swing 창이 Compose 위에 그려지는 문제). 쿠키는 JVM에 하나뿐이라 지금 열린 봇 것으로 갈아끼우는 `BotCookies`, 저장소는 봇마다 `userDataDirectory`.
안드로이드는 시스템 WebView + androidx.webkit(`WebMessageListener`, `addDocumentStartJavaScript`, 봇마다 `Profile`) — 기준 앱과 같은 방식(`BotWebViewContainer.java:1450-1490`).

### 7.6 이름·상표 — 변호사 확인 필요

- "BotFather"(BotFather 본뜸), JS 이름 `window.Telegram.WebApp`, 스크립트 주소 `telegram.org/js/telegram-web-app.js`, 링크 `t.me/...`.
- 지금: `window.Secretgram.WebApp`과 호환용 `window.Telegram.WebApp`(이름은 `WebAppNames.COMPAT` 상수 한 곳), 플랫폼 값 `tdesktop`/`android`(호환용 값). 미니앱 이용 약관 주소는 우리 것이 아직 없음(`MINI_APP_TERMS_URL` 자리표시) — **정원 결정 + 변호사 확인 필요**.
- 기술 선택지: 우리 앱이 `window.Secretgram.WebApp`을 주고 호환용 별칭 `window.Telegram.WebApp`도 줄지; 미니앱이 `telegram.org` 스크립트를 부르면 (가) 그대로 두기(텔레그램이 사용을 알게 됨) (나) WebView가 그 주소 요청을 가로채 우리 구현을 주기. 둘 다 정원·변호사 결정.
- 텔레그램 공개키·`WebAppData` 상수는 호환용 프로토콜 값일 뿐, 우리 서명은 **우리 키**로.

---

## 8. 요약

**숫자:** BotFather 관리 명령 **29개**(+/start /help = 31; 공식 문서 22 + /help 화면 7), Bot API **194개 메서드**(Bot API 10.5, 2026-11-22; 우리 **39개**), 미니앱 `WebApp` **최상위 72개**(필드 33 + 메서드 39), 하위 객체 87개, 이벤트 44개 → JS 전체 **203개**(우리 0). "300"에 가장 가까운 것: **31 + 194 + 72 = 297**.

**지금 우리:** BotFather 관리 명령 29개 중 ✅ 7 (`/token` `/revoke` `/setdescription` `/deletebot` `/setjoingroups` `/setprivacy` `/cancel`), 🟡 4 (`/newbot` `/mybots` `/setcommands` `/setinline`), 🔴 18. 미니앱 0/203, 관련 Bot API 0/10.

**빠진 것, 순서대로:**
1. 봇 프로필 칸 + 명령: `/setname`, `/setabouttext`, `/setuserpic`, `/newbot`에 이름 단계, `/setcommands` 형식(`명령 - 설명`, `/empty`).
2. `/mybots` 인라인 버튼 메뉴 (API Token / Edit Bot / Bot Settings / Transfer Ownership / Delete Bot).
3. Bot API "봇 자신" 메서드(`setMyCommands`, `setMyName`, `setMyDescription`, `setMyShortDescription`, `getMy*`, `setMySettings`, `setChatMenuButton`/`getChatMenuButton`) — BotFather와 같은 저장소.
4. 미니앱 핵심: 격리된 WebView + 다리, initData 서명(Ed25519 먼저), `web_app` 인라인 버튼·메뉴 버튼(`/setmenubutton`), `answerWebAppQuery`(사용자 기기가 MLS로 보냄), 3.3 1차 멤버.
5. `/newapp`…`/deleteapp` 직접 링크 앱, 메인 미니앱·스플래시.
6. 메시지 Bot API 넓히기(고치기·지우기·미디어·답장 키보드), 인라인 모드(`answerInlineQuery`, 자리표시 글, `/setinlinegeo`, `/setinlinefeedback`).
7. 주인 넘기기, 기본 관리자 권한, 관리 봇·게스트·봇끼리 대화.
8. 게임, 첨부 메뉴, `/setdomain`.
- 결제·Stars·선물·Paid Broadcast·비즈니스(Secretary): ⛔ **정원 결정 + 변호사 확인 필요**. 이름 "BotFather"·`Telegram.WebApp` 호환: **변호사 확인 필요**.
