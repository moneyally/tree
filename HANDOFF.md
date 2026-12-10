# HANDOFF — continue here in a new session

## 0. 지금 상태 (2026-11-29, 최신 — 아래 1장부터는 예전 기록)

> 한국어 요약: 제품 이름은 **Secretgram**. 오픈소스 메신저(기준 앱)의 기능과 앱 안 디자인을
> 그대로 따라 만들고, 이름·로고만 우리 것. 서버·끝단 암호화(MLS)는 우리 것(1:1·그룹·채널 전부).
> 정원 결정(2026-11-29): 클린룸 규칙 폐지, 기준 앱 소스(GPL) 읽기 허용, 허락 없이 끝까지 진행.
> 모르는 건 추측 말고 기준 앱 소스(git clone)·검색으로 대조. 진행하면서 이 파일과 CLAUDE.md를 계속 고친다.

**작업 브랜치:** `claude/ui` (앱 화면 전체가 여기). `main`은 오래된 0단계. 웨이브마다 커밋+푸시.

**기준 앱 소스 받는 법(대조용, 저장소에 넣지 않음):**
```
git clone --depth 1 --filter=blob:none --sparse https://github.com/DrKLO/Telegram tg
cd tg && git sparse-checkout set TMessagesProj/src/main/res/values TMessagesProj/src/main/assets TMessagesProj/src/main/java/org/telegram/ui/ActionBar
```
- 문구 전체(기능 목록): `TMessagesProj/src/main/res/values/strings.xml` (약 11,700줄)
- 색: `ui/ActionBar/ThemeColors.java`(낮 기본값), `assets/night.attheme`(밤). 우리 `apps/ui/.../Theme.kt`가 이 값을 씀.
- 고스트 모드 같은 추가 기능의 참고: AyuGram(기준 앱의 GPL 포크).

**빌드·테스트 (컨테이너가 새로 시작되면 작업 폴더·안드로이드 SDK·gradle 캐시가 사라짐):**
- 엔진: `cargo test -p tree-core`, `cargo test -p tree-client --test <name>` (진짜 서버를 테스트가 띄움)
- PC 앱 전체: `sh scripts/desktop_test.sh` (서버 띄우고 모델 테스트 + 스크린샷). 스크린샷 위치는 `TREE_SHOTS`.
  특정 테스트만: 스크립트 마지막 gradle 줄에 `--tests app.tree.desktop.ScreenshotTest` 붙인 사본을 씀.
- 안드로이드: SDK 필요(`scripts/android_lib.sh`, FFI 바뀌면 .so 다시 빌드). 이 컨테이너엔 지금 SDK 없음.

**웨이브 진행표:**
| 웨이브 | 내용 | 상태 |
|---|---|---|
| W0 | 규칙 변경, Secretgram 이름·로고(말풍선+열쇠구멍, 파랑→보라 타일), 기준 앱 색 테마, 고스트 모드 | 됨(802be36) |
| W2 | 모든 화면 폰트·간격·겹침, 기준 앱 치수·설정 순서·아래 탭·반응형 | 됨(ca81245), 화면 늘 때마다 다시 봄 |
| W1 | 기준 앱 기능 대조표 `docs/PARITY.md` | 됨(802be36) |
| W-P | 자체 프리미엄(서버 서명 구독, 이름·답장 색, 답장 배경 이모지, 이모지 상태) | 됨(05b9a83) |
| B1 | 대화 목록: 밀기·여러 개 선택·삭제/기록 지우기+되돌리기·폴더 탭·보관함 설정 | 됨(5ed500b) |
| B2 | 대화방: 인용 답장, 삭제 대화상자(나만/모두), 사유 신고, 읽은 사람, 퀴즈·결과 숨기기, 체크리스트, 연락처 카드, 첨부 순서 | 일부 됨 — 서식 막대·밑줄·링크, 투표 v2 설정 전부, 앨범·설명·원본·스포일러, 다른 대화에 답장, 접속하면 보내기도 됨 — 남은 것: 답장 옵션 시트, 음악, 영상 메시지 녹화 UI, 녹음 고정·밀어서 취소, 안드로이드 여러 장 고르기 |
| B3~B9 | `docs/PARITY_SCREENS.md` 49장 순서(이모지·스티커·GIF, 계정·개인정보, 알림·데이터, 그룹·채널 관리, 보기, 선물, 큰 설계) | 이후 |

**정원이 추가로 요청(2026-11-29):** 자체 프리미엄 결제(인용·이름 색, 이모지 상태, 프리미엄 이모지), 이모지·움직이는 이모지·스티커·GIF 전부.
결제는 스토어 결제/PG 계약이 필요해 실제 결제 연결은 변호사 확인 필요. 기준 앱의 움직이는 이모지·스티커 그림은 기준 앱 회사 저작물이라 못 가져옴(코드만 GPL) → 오픈 라이선스 세트(Noto 움직이는 이모지 CC BY 4.0 등)로.

**디자인 기준(W2, 기준 앱 소스에서 읽은 값 — 추측 금지, 바꿀 땐 소스와 다시 대조):**
- 색: `ThemeColors.java`·`night.attheme` → `Theme.kt` (TreeColors/TreeExtra).
- 치수: `Theme.kt`의 `Dims`(대화 목록 행 70dp·사진 52dp·글자 76dp·구분선 72dp — DialogCell; 설정 행 50/60dp·타일 28dp 모서리 10dp 그라데이션 — SettingsActivity.SettingCell, IconBackgroundColors; 아래 탭 56dp·여백 8dp·탭 최대 84dp·라벨 12 — MainTabsActivity/GlassTabView; 말풍선 모서리 17dp — SharedConfig.bubbleRadius; 연락처 행 58dp·사진 46dp — UserCell).
- 글자: `TgText`(목록 이름 16 Medium·미리보기 15·시간 12, 본문 16, 이름·답장 14, 메시지 시간 12, 설정 16/13).
- 폰트: 기준 앱은 시스템 폰트 + 굵은 글씨는 Roboto Medium(500). 안드로이드는 시스템 폰트(`font = null`),
  PC는 Noto Sans KR(OFL, `apps/desktop/src/main/resources/font`)을 넣음. 굵기는 전부 Medium.
- 설정 첫 화면 순서·문구: `SettingsActivity.fillItems` 그대로, 우리 것(고스트 모드·공개 공간·정원사·고급)은 그 아래 묶음.
- 떠 있는 막대 아래 페이드(겹침 방지): 기준 앱 `fadeView` 60dp → 대화방 위·아래, 홈 탭 아래.
- 반응형: 너비 720dp 이상이면 왼쪽 탭 + 오른쪽에 연 화면(`AppRoot.kt` BoxWithConstraints).
- 화면 점검: `ScreenshotTest`가 폰(412)·작은 폰(360)·PC(1180) 46장을 찍음. 바꾸면 전부 다시 보고 폰트·간격·겹침 확인.

**입력창(2026-11-29, 정원 요청 "입력창 전부 텔레그램에 맞춰"):** 기준 앱 소스에서 뽑은 명세 `docs/COMPOSER_SPEC.md`(숫자마다 file:line).
구현 `apps/ui/.../Composer.kt`: 유리 알약(좌우 7·아래 9dp, 반지름 22, 최소 44), 칸 44×44, 이모지(왼쪽 2dp)·입력(18sp, 52dp부터, 6줄)·클립(글 쓰면 접힘)·
38dp 파란 원 보내기/마이크(알약 안), 답장/인용/다른 대화 답장 패널 48dp(알약 안), 길게 눌러 녹음(150ms, 왼쪽 140dp 밀면 취소, 위 57dp 고정, 82dp 큰 원),
보내기 길게 = 예약 → 접속하면 보내기 → 소리 없이(기준 순서), 채널 관리자 "방송" 힌트+종, 느린 모드 m:ss, 제한 문구, 채널/방송 그룹 멤버는 알림 켜기/끄기 알약.
아직: 말풍선 미리보기식 보내기 메뉴, 영상 메시지 토글(카메라), 잠금 뒤 일시정지·미리듣기 다듬기, 유리 뒤 흐림(블러) — Android 12+에서 추가 예정.

**B2 엔진 메모:** 인용 = `Payload::Text.q`(답장 `re`가 있어야 하고, 보내는 쪽·받는 쪽 모두 원문 안에 있는 글인지 검사 — 서식 기호 `*_~`|`는 빼고 비교).
퀴즈 = `PollDef.correct/expl/hide`(답 하나, 바꾸기 불가, 정답은 답했거나 마감됐거나 만든 사람일 때만 보임). 체크리스트·연락처 카드 = `crates/tree-client/src/checklist.rs`
(`todo`/`todo_mark`/`todo_add`/`contact`, 상태는 기기 앱 데이터 `todo/<그룹>/<id>`, 권한은 받는 기기마다 검사). 나만 지우기 = `delete_for_me`. 테스트 `tests/b2_extras.rs`.
UI는 `apps/ui/.../MessageExtras.kt`(주의: `ChatExtras.kt`는 서식·멘션·선택 막대 파일, 다른 것).

**BotFather(2026-11-29, 정원 요청 "커맨드도 똑같이, 300개"):** 사양 `docs/BOTFATHER_SPEC.md`(5.1 표가 상태).
- 명령 31개를 @BotFather 이름·순서·단계대로: `/newbot` 이름→아이디, 봇 명령은 답장 버튼(@봇)으로 고르기, `/setcommands` `명령 - 설명`·`/empty`,
  `/mybots` 인라인 버튼 메뉴(같은 메시지 고치기: API Token / Edit Bot / Bot Settings / Payments(규칙 5 안내) / Transfer / Delete),
  미니앱·게임 만들기·고치기·지우기(직접 링크 `tree://app/<봇>/<짧은이름>`), 메인 미니앱·메뉴 버튼·기본 관리자 권한·도메인 저장.
  우리 것(`/setdirectory`, 스티커 팩 명령)은 `/help` 맨 아래 "Secretgram" 묶음에 그대로 둠.
- 코드: `apps/shared/.../BotFather.kt`(대화), `BotFatherStrings.kt`(ko·en 문구, 영어는 BotFather 문구 기준),
  서버 `crates/tree-server/migrations/0018_bot_profile.sql` + `bots.rs` `apply_profile`(BotFather와 앞으로의 Bot API `setMy*`가 같이 쓸 한 곳),
  `GET /v1/bots/{id}/apps`, `PUT|DELETE /v1/bots/{id}/apps/{kind}/{short}`, `POST /v1/bots/{id}/transfer`.
  봇 사진은 암호화 첨부로 올리고 참조(`id.key.size.sha.v`)를 공개 프로필에 저장 (`upload_bot_picture`/`bot_picture`). 첨부 보관 기간이 지나면 사라짐(스티커 팩과 같음).
- 테스트: 서버 `tests/bots.rs` `profile_fields_apps_and_transfer`, PC `BotsModelTest.botFatherFollowsTheReferenceSteps`.
- 됨(W-botapi): Bot API 봇 자신 14개·메뉴 버튼 2·logOut/close·메시지 13개 → 게이트웨이 39/194 (`docs/PARITY.md` 13절). 다음: 미니앱 화면(WebView+다리, 사양 6.3).
- 됨(W-bots): 버튼 종류 전부·답장 키보드·ForceReply·인라인 모드("@봇 질의", 봇에게만 끝단 암호화)·게임·주사위(서버 서명)·장소·파일·전달/복사·대화 관리·주제·스티커 세트 → 게이트웨이 110/194. 엔진 `crates/tree-client/src/bot_kit.rs`, 게이트웨이 `rich.rs`·`markup.rs`·`parse.rs`·`inline.rs`·`chats.rs`·`stickersets.rs`, 서버 `dice.rs`, 앱 `apps/shared/.../BotKit.kt`·`apps/ui/.../BotKeyboards.kt`, 테스트 `tests/bot_kit.rs`·`BotKitTest`.
- (고침) 게이트웨이 1,100개 테스트: 서버 도배 제한(429)에 걸려 메시지가 줄에 묶였던 것 → 테스트 서버 설정에서 보내기 제한을 올림.
- 주의: 여러 작업 폴더가 같은 `target`을 쓰면 서로의 크레이트를 덮어써서 테스트가 엉뚱한 코드를 돌림 → 작업 폴더마다 자기 `CARGO_TARGET_DIR`.

**미니앱(2026-11-29 W-miniapp):** 상태 `docs/BOTFATHER_SPEC.md` 5.2, 방식 7.4a, PC WebView 선택 근거 7.7.
- 서버 `crates/tree-server/src/webapp.rs`(+`migrations/0040_webapp.sql`): initData를 **서버 자기 Ed25519 키**로 서명(토큰 안 씀, 공개키 `GET /v1/webapp/key`), query_id는 (봇·사람·기기·chat_instance)에 묶고 한 번만. 시험값은 `webapp::tests`(Node.js로 따로 검증).
- 엔진 `crates/tree-client/src/webapp.rs`: 실행마다 X25519 키 → 봇 답은 HPKE 봉인 → 기기가 MLS로 "via @봇"(`Payload::WebApp`). CloudStorage는 서버에 HMAC 열쇠+AES-GCM 값만(열쇠는 `self_sync`로 내 기기끼리). `Button.web_app` 추가.
- 게이트웨이 `crates/tree-bot-gateway/src/webapp.rs`: answerWebAppQuery·savePrepared*·setUserEmojiStatus·sendChatJoinRequestWebApp·answerChatJoinRequestQuery, 업데이트 web_app_data·users_shared·chat_join_request. 테스트 `tests/webapp.rs`.
- 앱: 다리 `apps/shared/.../webapp/WebAppBridge.kt`(기준 `BotWebViewContainer.java` 이벤트 그대로) + 페이지 스크립트 `apps/ui/src/main/resources/webapp/bridge.js`(`window.Telegram.WebApp`·`window.Secretgram.WebApp`, 이름은 `WebAppNames.COMPAT` 한 곳 — 변호사 확인 필요), 시트 `MiniAppSheet.kt`, 띄우기 `MiniAppLaunch.kt`. PC는 JavaFX WebView(`apps/desktop/.../MiniAppWebView.kt`, 테스트는 Monocle 헤드리스), 안드로이드 `AndroidMiniApp.kt`(**SDK 없어 컴파일 못 해 봄**).
- `/setattach`도 됨(첨부 메뉴 끝 봇 타일). claude/ui 합친 뒤(2026-11-30): 버튼·via·Shared는 W-bots 엔진(`bot_kit.rs`) 하나로, 인라인 모드 web_app 단추·답장 키보드 web_app 단추·게임 URL이 미니앱 시트로, shareToStory(`stories.rs` 편집기), Serverless.call(봇 주인 서버 `<출처>/serverless/<이름>`). 남음: 미니앱 약관 주소(`MINI_APP_TERMS_URL`, 정원 결정), shareToStory 동영상.

**배경화면(2026-11-29, 정원 요청 "텔레그램 배경 전부, 프리미엄이면 상대에게도"):** 사양 `docs/WALLPAPER_PREMIUM_SPEC.md` A, 상태 `docs/PARITY_SCREENS.md` 4.2.
- 화면 `apps/ui/.../Wallpapers.kt`: 대화 배경 목록·색 고르기·미리보기, 4색 움직이는 그라데이션(`image.cpp` 계산법), 우리 무늬 4개. 모델 `apps/shared/.../Wallpaper.kt`(기준 앱 색 값 전부), 전역은 `Look.wpDay/wpNight`, 대화별은 엔진 `crates/tree-client/src/wallpaper.rs`(나만 / 프리미엄이면 상대에게도, `Payload::Wallpaper`), 테스트 `tests/wallpaper.rs`.
- 대화방 위·아래 페이드는 이제 배경색 칠하기가 아니라 메시지를 투명하게 지움(어떤 배경이든 맞음).
- (고침) QR 읽기가 가끔(약 1%) 실패: ZXing 위치 찾기 실패 → TRY_HARDER, PURE_BARCODE로 다시 시도 (`qr/Qr.kt`), 테스트 `QrTest.randomLinksAllReadBack`.

**B6 그룹·채널 관리(2026-11-29, 브랜치 claude/w-groups):** 상태는 `docs/PARITY_SCREENS.md` 31~41·44장, 규칙은 `docs/PROTOCOL.md` 6.11.3·6.11.4.
- 엔진: `tree-core/src/group_rights.rs`(관리자 권한 비트·직함·지정한 사람, 멤버 권한 `member_deny`, 예외 `exceptions`, 모양 `look`+그룹 사진) — **커밋마다 모든 기기가 `authorize`로 검사**(change_info / ban_users / manage_ranks / add_admins, 자기가 지정한 관리자만, 가진 권한만). 메시지는 `tree-client/src/rights.rs` `payload_right`로 보내는 쪽·받는 쪽 둘 다 막음.
- 초대 링크: 링크별 승인·사용 수·들어온 사람·편집(한도는 줄이기만)·취소 목록·기본 링크(`invites.rs`). 주제: 색·이모지 아이콘·고정(3)·General 숨기기·삭제(`topics.rs` `TopicExt`). 200명 넘으면 "슈퍼그룹" 줄(`admin_log.rs`).
- 화면: `GroupRights.kt`(권한·예외·관리자·멤버), `GroupPages.kt`(종류·링크·모양·주제·방송 그룹), `GroupCreate.kt`(새 그룹 2단계, 새 채널 3단계), 라우트는 `Route.GroupAdmin(chat, "rights:<id>"…)` + `Route.NewChannel`.
- 테스트: `cargo test -p tree-core`(group_rights 단위), `tree-client --test b6_rights`(8), PC `GroupRightsTest`(스크린샷 g01~g23).

**계정·링크 미리보기·2단계 인증(2026-11-29, 브랜치 claude/w-accounts):** 상태는 `docs/PARITY_SCREENS.md` 1·2·5·8·11·26.6장.
- 여러 계정: `apps/shared/.../Accounts.kt` — 계정마다 암호화 프로필 파일(`profile.db`, `profile-2.db`…)과 AppModel 하나씩, 3개(프리미엄 4개). 색인 파일 `accounts`에는 번호·시간만. 같은 잠금 문장이면 함께 열림, 다르면 잠긴 계정으로 보임. 앱 잠금은 모든 계정을 닫음, 로그아웃은 다음 계정으로. 알림: 계정 이름·"모든 계정"·계정별 알림 설정 파일. UI `AccountsUi.kt`(프로필 탭 길게, 설정·계정 화면 목록, 추가, 한도). PC `Main.kt`, 안드로이드 `TreeApplication`/`MainActivity`(미컴파일).
- 링크 미리보기: 보내는 기기가 직접 페이지를 가져옴(`tree-client/src/link_preview.rs`, 서버는 링크를 모름), 사진은 암호화 첨부(`Payload::Text.preview.img`, 추가 필드 site/img/above/small). UI `LinkPreviewUi.kt`, 모델 `LinkPreviews.kt`. 테스트 `tests/link_preview.rs`, PC `LinkTwoStepTest`.
- 2단계 인증: 비밀번호를 복구 문구에 더함(`tree-core/src/recovery.rs` Argon2id+HKDF, 힌트 AES-GCM 봉인), 서버 `recovery_password.rs`(마이그레이션 0027), 엔진 `recovery_password.rs`, UI `TwoStepUi.kt`(설정 흐름·새 기기 복구 화면). 복구 이메일 ⛔.
- 패스키: 서버 WebAuthn `passkeys.rs`(마이그레이션 0028, `PASSKEY_RP_ID` 없으면 꺼짐), 엔진 `passkeys.rs`, UI `PasskeysUi.kt`, 안드로이드 `AndroidPasskeys.kt`(Credential Manager, 미컴파일). PC는 시스템 패스키 API 없음 → 기준처럼 행 숨김.
- 주의: gradle 공유 캐시가 가끔 깨져 `Could not find ...jar`가 나면 캐시 파일로 만든 로컬 저장소를 `--init-script`로 앞에 붙여 돌렸음.
**스토리(2026-11-29, 브랜치 claude/w-stories):** 설계 `docs/PROTOCOL.md` 8.17, 형식 `docs/APP_PROTOCOL.md` 12, 상태 `docs/PARITY_SCREENS.md` 45장.
- 사진·영상은 새 키로 암호화한 첨부(서버엔 암호문 + 만료 6/12/24/48시간 + 삭제 토큰 해시, `migrations/0026_attachment_expiry.sql`), 키·설명은 허용된 1:1 대화마다 MLS로(공유 그룹은 시청자끼리 서로를 알게 돼서 안 씀). 본 것·반응·답장도 같은 1:1 대화로 올린 사람에게만, 채널은 올린 관리자 기기에만.
- 엔진 `tree-client/src/stories.rs`(테스트 `tests/stories.rs`), FFI `tree-ffi/src/stories.rs`, 모델 `Stories.kt`, 화면 `StoriesUi.kt`(줄·보기·카메라/편집·공개 범위·본 사람·스텔스·게시물·보관함), PC 테스트 `StoriesTest`.
- 남은 것: 동영상 재생(PC 재생기 없음), 위젯·음악·라이브, 앨범 만들기 화면, 안드로이드 카메라 코드 컴파일 확인.

**통화(2026-11-30, 브랜치 claude/w-calls):** 설계 `docs/PROTOCOL.md` 8.18, 상태 `docs/PARITY_SCREENS.md` 43장.
- 신호(울림·받기·거절·SDP·ICE)는 MLS 메시지(`Payload::Call`, `tree-client/src/calls.rs`), 미디어는 `crates/tree-call`(str0m WebRTC + OpenSSL DTLS-SRTP, SFrame RFC 9605 키 = MLS exporter, Opus, H.264). 서버는 TURN 자격만(`GET /v1/calls/ice`, coturn `deploy/coturn/`).
- 화면 `apps/ui/.../CallScreens.kt`(1:1·암호 이모지·통화 기록·그룹 통화·통화 줄), 모델 `apps/shared/.../Calls.kt`, PC 장치 `DesktopCallDevices.kt`, 안드로이드 `AndroidCallDevices.kt`(미빌드).
- 테스트: `cargo test -p tree-client --test calls`, `cargo test -p tree-call`, PC `CallsTest`(스크린샷 c01~c19). 그룹 통화는 중계 서버 `crates/tree-sfu`(키 없이 SFrame 암호문만 전달, 배포는 `deploy/README.md`)가 있으면 1000명, 없으면 메시 8명. 녹음은 녹음하는 사람 기기에만, 통화 링크 = 대화 초대 링크(`tree://call/`). H.264 특허는 변호사 확인 필요.

**고스트 모드(W0):** 기능 5개, 전부 기본 꺼짐, 설정 → 고스트 모드(체크박스).
`user.ghost_no_read`·`ghost_no_typing`·`ghost_offline`(보내지 않고 남의 것은 봄),
`user.ghost_keep_deleted`·`ghost_keep_edits`(남이 지우거나 고친 원문을 기기 DB `tree_ghost`(스키마 v6)에만 보관,
지운 건 흐리게+"상대가 삭제함", 수정은 "수정됨" 누르면 기록). 엔진 테스트 `crates/tree-client/tests/ghost.rs`.

**돈 관련 기능(스타·선물·지갑·결제·프리미엄·광고 수익):** 규칙 5(포인트는 사람 사이로 안 옮김)와 충돌,
변호사 확인 필요. 대조표에 "정원 결정 필요"로 따로 둔다.


> 한국어 요약: 0단계(핵심·서버·저장소 암호화·검증·명세·형식 검증·실측)와 ① 핵심 버그 수정(3.1)은 main에 들어가 있어.
> 다음은 ② 서버 커밋 순서 + 크기 제한 ③ 명령줄 앱으로 서버 경유 대화 ④ 전체 재검증 ⑤ 헤츠너 배포 순서야.
> 보고는 한국어 반말, 결론 먼저. 직접 돌려본 것만 "됐다".

Read `CLAUDE.md` first (hard rules), then this file, then `docs/STATUS.md` (design vs. code, work order),
then `docs/PROTOCOL.md`. Data layouts: `docs/SCHEMA.md`.

## 1. GitHub access (no keys from the owner, ever)

- Repo: `moneyally/tree`. If it is not visible in the session, attach it with the `add_repo`
  tool (owner `moneyally`, repo `tree`, access `push`), clone with
  `git clone --depth 1 https://github.com/moneyally/tree <dir>` (long timeout), then
  `register_repo_root`.
- Push: plain `git push -u origin <branch>`; the session proxy authenticates.
- PRs: `python3 .claude/skills/tree-deploy/scripts/pr.py create|status|merge|list`
  (uses the session's `GH_TOKEN` placeholder). Steps: `.claude/skills/tree-deploy/SKILL.md`.
- Always work on `claude/<topic>` branches; merge to `main` only after the checks in section 4 pass.
- Shallow clone cannot see a pushed branch: `git config --add remote.origin.fetch '+refs/heads/<b>:refs/remotes/origin/<b>' && git fetch origin`.
- The internal design document (Korean, v1–v5) is pasted by the owner into the chat. It names
  other companies: **never commit it or quote it in the repo.**

## 2. What is on `main` (PR #1–#4, plus HANDOFF 3.1)

| Area | Where | State |
| --- | --- | --- |
| E2E groups | `crates/tree-core` | MLS on OpenMLS 0.9, hybrid suite `0x004E` (ML-KEM-768 + X25519, AES-256), outer envelope seal (F-001), welcome key-package restore (F-006), two-phase commits (F-003 client side), member ids (F-008), proposals rejected (F-007), 2 past epochs (F-002), own-commit echoes (F-004), adds without update path |
| Feature registry | `crates/tree-core/src/features.rs` | apply/release for every feature, permanent locks, internal kinds, chat lock of user preferences (`LOCKED_BY_CHAT`), bot owner check |
| Encrypted local storage | `crates/tree-core/src/storage` | SQLCipher + Argon2id (64 MiB, 3 passes), restart-safe, `Client::create/open`, `load_group` |
| Server | `crates/tree-server`, `docs/SERVER_API.md`, `deploy/` | accounts (PoW), signed requests, one-time key packages, mailboxes (30-day purge), operator flags, rate limits, no IP/body logs, Docker + Caddy |
| Spec | `docs/PROTOCOL.md` | Tree v1 = MLS + hybrid suite (no own ratchet; HQC not in v1), byte formats, claims C1–C11, metadata table, open questions Q1–Q10 |
| Formal | `formal/` | ProVerif 2.05 models: seal, commit ordering, removal secrecy, PCS, FS + 4 negative controls. `PROVERIF=/opt/opam/default/bin/proverif sh formal/run.sh` (install ProVerif via opam if missing) |
| Tests | `docs/TESTING.md` | 100 tests pass; core mutation score 100% (102 mutants) at PR #3 |
| Benchmarks | `docs/BENCHMARKS.md`, `examples/bench_groups.rs` | groups up to 2,000 leaves |
| Recovery | `docs/RECOVERY_THREAT_MODEL.md` | phrase, passphrase, future PIN realms, passkey |

## 3. Next work, in order

### 3.1 Core fixes (`crates/tree-core`, branch `claude/core-fixes`) — DONE
Merged. What was left out on purpose: binary storage encoding (item 6, not contained enough: needs a codec for
every OpenMLS stored type plus a migration; see `docs/BENCHMARKS.md` rec. 7). Core API for the app / CLI:
`Group::add(&[key packages]) / remove(&[MemberId]) / refresh_keys -> PendingCommit`, then
`confirm_commit` (server said 200) or `discard_commit` (409); `pending_commit()` after a restart;
`Incoming::{Message{from,name,body}, GroupChanged{.., own_commit_discarded}, OwnCommitMerged, RemovedFromGroup, OwnEcho}`;
`Group::should_refresh_keys()` after joining. Original task list, for reference:
1. **F-003 two-phase commits.** add/remove/refresh return a pending commit (sealed bytes, optional welcome,
   group id, epoch) and do not merge. `confirm_commit()` after server accept, `discard_commit()` on reject.
   While pending: no new commit, receiving works; a winning commit for that epoch arriving while ours is
   pending discards ours automatically and says so. Welcome only delivered if our commit wins.
   Survives restart. Keep a confirm-immediately helper for tests/demo only.
2. **F-007** reject member proposals and external join proposals (never stored); own commits never include
   others' proposals; commit referencing an unknown proposal fails cleanly. Provide or document "leave group".
3. **F-008** members identified by member id; `members()` returns id + display name + duplicate flag;
   `remove` takes member ids (several in one commit, e.g. all devices of a user).
4. **F-002** application messages from up to 2 past epochs decryptable (`max_past_epochs`); past-epoch commits rejected; document FS cost.
5. **F-004** echo of our own confirmed commit returns `Incoming::OwnEcho`.
6. **Benchmarks:** adds without update path by default; "send one key update soon after joining" hint;
   smaller stored state (binary vs JSON) only if safe and contained.
7. **Registry:** internal kinds SecurityPolicy / ChatPolicy / UserPreference / ModerationPolicy /
   BillingCapability (public API unchanged); bot-scope owner permission check; Chat-level release locks
   the same key for users (LOCKED_BY_CHAT).
8. Envelope compare via the `subtle` crate.

### 3.2 Server (`crates/tree-server`, after 3.1) — DONE
`POST /v1/commits` per PROTOCOL.md 7.4, `/v1/messages` refuses commits / proposals / welcomes,
commit and welcome 4 MiB, 2048 devices; tests in `crates/tree-server/tests/commits.rs`
(incl. 8 devices racing for one epoch) and `real_messages.rs` (parser vs. real core bytes). Original list:
1. **Commit ordering endpoint** per `docs/PROTOCOL.md`: first commit per (group, epoch) wins, idempotent
   retry, conflict response; device eligibility set so non-members/removed members cannot grab the slot;
   welcome travels in the same request and is delivered only if the commit wins.
2. **Size limits** from `docs/BENCHMARKS.md`: hybrid welcomes exceed 256 KiB from ~150 leaves; raise
   limits for commits/welcomes (or deliver the tree separately) and handle >1000 recipients.
3. Update `docs/SERVER_API.md` and server tests (incl. concurrent commits for the same epoch).

### 3.3 CLI client (`crates/tree-cli`, new) — DONE
`crates/tree-client` (all client logic, for the apps too) + `crates/tree-cli` (`tree` binary);
`scripts/cli_demo.sh` runs a real server and two CLIs; `crates/tree-client/tests/end_to_end.rs`.
Found and fixed F-009 (names in key packages). App payloads: `docs/APP_PROTOCOL.md`. Original task:
Encrypted profile (`Client::create/open`), signup with PoW, key package upload, create group,
invite by account id (claim key packages), send/receive via long-poll, confirm/discard pending commits.
Demonstrate two CLIs chatting end to end through a locally running server (and later the Hetzner one).

### 3.4 Full re-verification before merging each step
`cargo build --workspace`, `cargo test --workspace`, `cargo clippy --workspace --all-targets` (0 warnings),
`cargo mutants -p tree-core` and `-p tree-server` (kill or justify every missed mutant),
`formal/run.sh` ("all results as expected"), `check_public_text.py`, demos run.
Record new findings in `docs/SECURITY_FINDINGS.md`.

### 3.5 Deploy to the owner's Hetzner server
Owner already has a server. Do not ask for passwords or keys in chat. Options to offer:
(a) owner runs `deploy/README.md` steps himself; (b) a GitHub Actions deploy workflow using an SSH key the
owner stores as a repository secret. Mark the access-log retention question "변호사 확인 필요".

Status: prepared, waiting for the owner's choice. `deploy/README.md` (a) and
`.github/workflows/deploy.yml` (b, manual only, needs the owner's secrets) are both ready.

### 3.6 After that (stage 1 apps) — IN PROGRESS
Done on the branch stack (`claude/cli` … `claude/organize`, see docs/STATUS.md): usernames,
requests/blocking, safety numbers, admins and chat settings, files, history, reports with
franking, recovery phrase, invite links, push wake-ups, key refresh schedule, anti-spam
limits, account deletion, read receipts/typing/notes/folders, UniFFI bindings
(`crates/tree-ffi`; Python, Kotlin/JVM and Swift each run against a real server),
desktop app (`apps/desktop`, tested against a real server, screens rendered off-screen) and
Android app (`apps/android`, APK builds; not run on a device: no emulator in the cloud box).
Internal security review findings F-010..F-015 fixed. Swift 6 for Linux in `/opt/swift`.
Next: iOS (needs macOS), a push gateway with the platform push services (needs the owner),
notifications, packaging/signing, external review. Toolchains used: JDK 21, Gradle 8.14,
Android SDK 35 + NDK r27 in `/opt/android-sdk` (install steps in apps/android/README.md).

## 4. Open decisions for the owner
- License: Apache-2.0 (current) or AGPL-3.0.
- `docs/PROTOCOL.md` §12 open questions Q1–Q10 (provider choice, commit-slot freeze rule, leaving a group, inactive devices, …).
- Mac availability for iOS builds.

## 5. Notes
- Building from scratch takes ~15 min (SQLCipher + OpenSSL compiled in). `cargo-mutants` is slow on 2 vCPUs.
- Sub-agents need the owner's approval in the app; if launching them is rejected, work directly instead.
