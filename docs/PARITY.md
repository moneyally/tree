# 기준 앱 대조표 (Secretgram)

기준 앱(오픈소스 GPL 메신저, Android 판 `TMessagesProj`)의 기능을 빠짐없이 적고
Secretgram 현황을 맞춰 본 표. 근거는 기준 앱 `res/values/strings.xml`(약 11,700줄)의
문구 키와 화면 구조. 키는 대조할 때 `grep 'name="<키>'`로 찾는다.

표시: ✅ 됨 · 🟡 엔진에 있음/일부 · 🔴 없음 · 💰 돈 관련(정원 결정 필요, 변호사 확인 필요)
· ⛔ 우리 구조상 다르게(이유 적음)

Secretgram이 기준 앱과 다른 점(의도):
- 모든 대화가 끝단 암호화(MLS): 1:1, 그룹, 채널(비공개). 기준 앱의 "비밀 대화"가 기본값인 셈.
- 전화번호 없음: 아이디(@username)·QR·링크로 찾음.
- 서버에 대화 내용 없음: 클라우드 검색·서버 번역·서버 음성→글자 같은 기능은 기기 안에서 하거나 뺌.
- 추가 기능: 고스트 모드(읽음·입력 중·접속 숨기기, 지운 메시지·수정 기록 보기).

## 1. 설정 첫 화면 (키: `NotificationsAndSounds`, `PrivacySettings`, `DataSettings`, `ChatSettings`, `Filters`, `Devices`, `Language`)

| 항목 | 상태 | 메모 |
|---|---|---|
| 내 프로필 카드(사진·이름·아이디) | ✅ | |
| 계정(아이디, 소개 `Bio`, 생일 `Birthday`) | ✅ | 이름·성·소개(70/140자)·생일(연 숨김) — `account.rs`, `AccountScreens.kt` `EditAccountScreen`. 여러 아이디·실시간 확인 🔴 |
| 알림과 소리 | 🟡 | 알림 내용 보이기만. 대화 종류별(1:1·그룹·채널) 소리·진동·예외 `NotificationsExceptions`, 앱 안 소리 `InAppSounds`, 배지 숫자 `BadgeNumber`, "연락처가 가입함" 🔴 |
| 개인정보와 보안 | 🟡 | 아래 2장 |
| 데이터와 저장공간 | 🟡 | 자동 다운로드·정리만. 저장공간 사용량 `StorageUsage`, 보관 기간 `KeepMedia`, 데이터 사용량 `DataUsage`, 프록시 `ProxySettings`, 갤러리 저장 `SaveToGallery` 🔴 |
| 대화 설정 | 🟡 | 글자 크기·테마 ✅(설정 → 화면). 대화 배경 고르기 `ChatBackground`, 색 테마 `ColorTheme`, 밤 모드 자동 전환, 빠른 반응 고르기, 거리 단위 `DistanceUnits` 🔴. 스티커·이모지 세트 관리 ✅(B3, `StickersScreen.kt`) |
| 폴더 | ✅ | 공유 폴더(링크로 폴더 공유) 🔴 |
| 기기(세션) | ✅ | 기기 이름·마지막 활동 표시 🔴 |
| 언어 | ✅ | 한국어·영어 |
| 기능 소개·질문하기·개인정보처리방침 | 🔴 | 개인정보처리방침은 변호사 확인 필요 |
| 프리미엄·스타·선물·비즈니스 | 💰 | 아래 9장 |

## 2. 개인정보와 보안 (키: `Privacy*`)

| 항목 | 상태 | 메모 |
|---|---|---|
| 마지막 접속·온라인 `PrivacyLastSeen` | ✅ | 모두·연락처·아무도 + 항상/안 함 예외 + 읽은 시간 숨기기(1:1) — `account.rs`. 대략 시간(최근·이번 주) 🔴 |
| 프로필 사진 공개 `PrivacyProfilePhoto` | ✅ | 대화 상대·연락처·아무도 + 예외 |
| 전달 시 내 이름 연결 `PrivacyForwards` | 🟡 | 화면 ✅, 우리 전달은 보낸 사람을 안 붙여서 "아무도" 고정 |
| 통화 `PrivacyCalls` | ✅ | `PrivacyKind::Calls`(받는 기기가 검사, 거절 시 벨 안 울림) + P2P(`PrivacyKind::P2p`, 둘 다 허용해야 직접 연결, 아니면 중계만) |
| 그룹·채널에 초대 `GroupsAndChannels` | ✅ | user.group_add |
| 음성 메시지 받기 `PrivacyVoiceMessages` | 🔴 | |
| 메시지 받기(연락처만/유료) | 🟡 | 메시지 요청함·모르는 사람 막기 ✅, 유료 💰 |
| 생일·소개 공개 범위 `PrivacyBirthday`, `PrivacyBio` | ✅ | 규칙이 허락한 대화에만 `profile.about`으로 (`account.rs`) |
| 차단 목록 `BlockedUsers` | ✅ | |
| 암호 잠금 `Passcode` | ✅ | 앱 잠금(PIN·생체) |
| 2단계 인증 `TwoStepVerification` | ✅ | 새 기기 로그인 = 복구 문구이므로 비밀번호를 문구에 더함(Argon2id+HKDF, 힌트는 문구로 AES-GCM 봉인해 서버 보관, `recovery.rs`/`recovery_password.rs`). 설정·바꾸기·끄기·힌트·"비밀번호를 기억하나요?" 카드, 새 기기 복구 화면(힌트·잊었나요). 복구 이메일 ⛔(서버가 주소를 알게 됨) | `TwoStepUi.kt` |
| 패스키 `Passkey` | ✅/🟡 | 서버 WebAuthn 검사(ES256·EdDSA, 챌린지 1회·RP 해시·카운터, `tree-server/src/passkeys.rs`, `PASSKEY_RP_ID`), 추가·목록·삭제·패스키로 새 기기 로그인(`tree-client/tests/passkeys.rs` 소프트웨어 인증기로 통과). 안드로이드 Credential Manager 코드 `AndroidPasskeys.kt` — SDK 없어 미컴파일·미검증. PC는 시스템 패스키 API가 없어 기준처럼 행을 숨김 | `PasskeysUi.kt` |
| 메시지 자동 삭제 기본값 `AutoDeleteMessages` | ✅ | 기본값 화면·직접 시간·지금 대화에 적용, 대화별 메뉴 (`AccountScreens.kt`, `account.rs` `apply_default_ttl`) |
| 활성 세션 `SessionsTitle` | ✅ | 기기 화면 |
| 오래 안 쓰면 계정 삭제 `DeleteAccountIfAwayFor` | 🔴 | 서버 필요 |
| 연락처 동기화·추천 `SyncContacts`, `SuggestContacts` | ⛔ | 전화번호부를 서버에 안 올림 |
| 지도 미리보기·링크 미리보기 | 🟡 | 링크 미리보기 ✅(보내는 기기가 직접 가져옴, 서버는 링크를 모름, 사진은 암호화 첨부), 지도 미리보기는 지도 중계 쪽 |
| 고스트 모드(추가) | ✅ | 설정 → 고스트 모드 |

## 3. 대화 목록

| 항목 | 상태 | 메모 |
|---|---|---|
| 목록(사진·이름·마지막 글·시간·안 읽음 수·입력 중) | ✅ | |
| 폴더 탭 | ✅ | |
| 고정·보관·안 읽음 표시·알림 끄기 | ✅ | |
| 보관함 `ArchivedChats` | ✅ | 보관함 설정 `ArchiveSettings` 🔴 |
| 검색(대화·메시지·사람) | ✅ | 해시태그 검색 `Hashtags` 🔴, 날짜로 찾기 🔴 |
| 스토리 줄(목록 위) | ✅ | 7장 |
| 새 대화·그룹·채널 | ✅ | |
| 여러 대화 한 번에 선택 | 🔴 | |
| 밀어서 보관·고정·읽음 | 🔴 | |

## 4. 대화방

| 항목 | 상태 | 메모 |
|---|---|---|
| 보내기·받기·수정·삭제·답장·전달·반응·고정 | ✅ | |
| 인용 답장(일부만 골라 답장) `Quote` | 🔴 | |
| 여러 개 선택 | ✅ | |
| 예약 메시지 `ScheduledMessages` | ✅ | |
| 조용히 보내기 | ✅ | |
| 서식(굵게·기울임·가림·코드·인용) | ✅ | 서식 편집기·엔티티(밑줄·링크·코드 블록·펼치는 인용·날짜) ✅ (`entities.rs`, `RichText.kt`, PARITY_SCREENS 26.7) |
| 멘션·@모두 | ✅ | |
| 링크 미리보기 `LinkPreview` | ✅ | 보내는 기기가 페이지를 직접 가져와 OpenGraph(제목·설명·사이트·사진) → 사진은 암호화 첨부, 미리보기는 암호화된 메시지 안(`link_preview.rs`). 입력창 위 패널, 위/아래·사진 크게/작게·미리보기 안 함, 말풍선 카드 |
| 음성 메시지 | ✅ | |
| 영상 메시지(동그란) `RoundVideo` | 🔴 | 엔진 sendVideoNote 있음 |
| 음성→글자 `TranscribeVoice` | 🔴 | 기기 안에서만 가능하면 |
| 번역 `TranslateMessage` | 🔴 | 서버로 보내면 암호화 의미 없음 → 기기 안 번역만 |
| 사진·영상·파일·앨범 | 🟡 | 앨범(여러 장 묶음)·영상 미리보기 🔴 |
| 사진 편집 | ✅ | |
| 스티커·GIF·이모지 | ✅ | B3(2026-11-29): 기준 `EmojiView` 패널 — 이모지 8묶음·피부색·최근 48·키워드 검색, 스티커 즐겨찾기·최근·팩 줄·미리보기·팩 시트·설정, GIF 저장·인기·분류 칩(PARITY_SCREENS §23, §26.9-26.10). 글 안 커스텀 이모지 🔴, 스티커 반응 🟡 |
| 투표·퀴즈 `Quiz` | 🟡 | 투표 ✅, 퀴즈 모드 🔴 |
| 할 일 목록 `Todo` | 🔴 | |
| 위치·실시간 위치 | ✅ | |
| 연락처 보내기 | 🔴 | |
| 한 번 보기 | ✅ | |
| 가림(스포일러) | ✅ | |
| 메시지 효과 | 🔴 | |
| 대화방 안 검색 | ✅ | |
| 밀어서 답장 | ✅ | |
| 답장 누르면 원래 메시지로 | ✅ | |
| 날짜 떠 있는 표시 | ✅ | |
| 저장한 메시지 `SavedMessages` | ✅ | 내 메모. 태그 🔴 |
| 고스트: 지운 메시지·수정 기록 | ✅ | 추가 기능 |

## 5. 그룹·채널 (세부까지)

엔진 키는 `crates/tree-core/src/features.rs`의 `chat.*` / `channel.*`, 권한 비트는 `group_settings.rs`의 `perm`.

### 5.1 정보·편집 (`ChannelEdit`, `ManageGroup`)
| 항목 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 사진·이름 바꾸기 | ✅ | | |
| 설명 `DescriptionPlaceholder` | 🔴 | | 그룹 설정 확장에 넣어야 함 |
| 그룹/채널 종류: 공개·비공개 `MegaPublic`, `ChannelPublic` | 🟡 | chat.public_listing | 공개는 서버 평문 공간으로 따로 만듦. 비공개→공개 전환 🔴 |
| 새 멤버에게 이전 기록 `ChatHistory` | 🟡 | chat.history_share | 화면 🔴 |
| 연결된 토론 그룹 `DiscussionInfo`, `LinkedChannel` | ⛔ | channel.comments | 댓글은 채널 안에서(따로 그룹 연결 없음) |
| 주제 켜기 `Topics` | ✅ | chat.topics | |
| 반응: 전체·일부·없음 `AllReactions`, `SomeReactions`, `NoReactions` | 🟡 | chat.reactions | 켬/끔만. 허용 이모지 고르기 🔴 |
| 모양(색·이모지) `GroupAppearance` | 🔴 | | |
| 그룹·채널 삭제 `DeleteMega`, `DeleteChannelForAll` | 🔴 | | 모두에게서 없애기 |
| 소유권 넘기기 `EditAdminGroupTransfer` | 🟡 | chat.owner_succession | 넘기기 화면 🔴 |

### 5.2 멤버 권한 (`ChannelPermissions`, `UserRestrictions*`, `SendMedia*`)
| 권한 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 글 보내기 `UserRestrictionsSendText` | 🟡 | chat.restrict(발언 제한) | 모두에게 끄기 🔴 |
| 미디어 전체 `UserRestrictionsSendMedia` | ✅ | chat.media | |
| 사진·영상·파일·음악 따로 | 🔴 | | chat.media 하나뿐 |
| 음성 메시지 | ✅ | chat.voice | |
| 영상 메시지 | ✅ | chat.video_notes | 화면 🔴 |
| 스티커·GIF | ✅ | chat.stickers, chat.gifs | |
| 투표 | ✅ | chat.polls | |
| 링크 미리보기 넣기 `EmbedLinks` | 🔴 | | |
| 반응 보내기 | ✅ | chat.reactions | |
| 멤버 추가 `UserRestrictionsInviteUsers` | ✅ | chat.member_adds | |
| 고정 `UserRestrictionsPinMessages` | ✅ | chat.pins | |
| 정보 바꾸기 `UserRestrictionsChangeInfo` | 🔴 | | 지금은 관리자만 |
| 주제 만들기 | ✅ | perm topics | |
| 느린 모드 `Slowmode*` (끔·10초~1시간) | 🟡 | chat.slow_mode | 화면 🔴 |
| 예외(멤버별 권한) `UserRestrictionsCanDo` | 🟡 | 발언 제한 기간 ✅ | 멤버별 세부 권한 🔴 |
| 내보낸 사람 목록 `ChannelBlacklist` | 🔴 | | |
| 기간(1일·1주·영원 `UserRestrictionsUntilForever`) | 🟡 | | 1시간·하루·1주 ✅, 영원·직접 🔴 |

### 5.3 관리자 (`EditAdmin*`)
| 권한 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 관리자 지정·해제 | ✅ | | |
| 정보 바꾸기 `EditAdminChangeGroupInfo` | 🔴 | | 역할 권한에 추가 필요 |
| 다른 사람 메시지 삭제 | ✅ | perm delete | |
| 멤버 내보내기 `EditAdminBanUsers` | 🟡 | | 관리자면 가능, 권한 따로 🔴 |
| 초대·링크 `EditAdminAddUsersViaLink` | ✅ | perm add | |
| 고정 | ✅ | perm pin | |
| 주제 관리 | ✅ | perm topics | |
| 익명으로 보내기 `EditAdminSendAnonymously` | 🔴 | | |
| 관리자 추가 `EditAdminAddAdmins` | 🔴 | | 지금은 소유자만 |
| 통화 관리·스토리 | 🔴 | | 통화·스토리 생기면 |
| 채널: 글 올리기·다른 사람 글 수정 `EditAdminPostMessages`, `EditAdminEditMessages` | 🟡 | | 글 올리기 ✅, 남의 글 수정 🔴 |
| 직함 `EditAdminRank` | 🟡 | 역할 이름 | 역할로 대신. 사람별 직함 🔴 |
| 누가 지정했는지 `EditAdminPromotedBy` | 🔴 | | |

### 5.4 초대 링크 (`InviteLinks`)
| 항목 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 기본 링크·취소 | ✅ | chat.invite_link | |
| 링크 여러 개·이름 `LinkNameHint` | 🔴 | | |
| 만료 시간·사용 횟수 `LinkExpiresIn` | 🔴 | | |
| 링크별 가입 승인 | 🟡 | chat.join_approval | 그룹 전체만 |
| 링크로 들어온 사람 보기 | 🔴 | | |

### 5.5 설정 (`ChannelSettings`)
| 항목 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 가입 승인 `ApproveNewMembers` | ✅ | chat.join_approval | |
| 멤버만 글쓰기 `ChannelSettingsJoinToSend` | ⛔ | | 비공개 그룹은 멤버만 있음 |
| 멤버 목록 숨기기 `ChannelHideMembers` | 🔴 | | MLS에선 멤버가 서로 알아서 화면만 숨김 |
| 강한 스팸 차단 `ChannelAntiSpam` | ⛔ | | 서버가 내용을 못 봄 |
| 저장·전달 막기 `RestrictSaving` | ✅ | chat.forwarding, chat.screenshot_block | |
| 채널 서명 `ChannelSignMessages`, 작성자 프로필 표시 | 🟡 | channel.signatures | 프로필 표시 🔴 |
| 자동 번역 `AutoTranslate` | 🔴 | | 기기 안 번역 생기면 |
| 환영 메시지 | ✅ | chat.welcome | 추가 기능 |

### 5.6 멤버·관리 기록
| 항목 | 상태 | 엔진 | 메모 |
|---|---|---|---|
| 멤버 목록·검색 `GroupMembers` | 🟡 | | 목록 ✅, 검색 🔴 |
| 구독자 목록(채널, 관리자만) `ChannelMembersInfo` | 🟡 | | |
| 관리 기록 `EventLog` | ✅ | chat.admin_log | 필터(사람·종류) `EventLogAllAdmins` 🔴, 지운 메시지 보기 🔴 |
| 통계 | 🔴 | | 기기 안 집계 |
| 부스트·수익 | 💰 | | |

## 6. 통화

| 항목 | 상태 | 메모 |
|---|---|---|
| 1:1 음성·영상 통화 `VideoCall` | ✅ PC / 🟡 안드로이드(코드만, SDK 없어 미빌드) | `crates/tree-client/src/calls.rs`(신호·상태·키·기록), `crates/tree-call`(WebRTC: str0m+OpenSSL DTLS-SRTP, SFrame RFC 9605 키는 MLS exporter, Opus, H.264), PROTOCOL.md 8.18. 테스트 `tree-client --test calls`, `tree-call --test loopback`, PC `CallsTest` |
| 그룹 통화 `GroupCall` | ✅ | 중계 서버 `crates/tree-sfu`(SFrame 암호문을 키 없이 전달, 1000명) 또는 메시 8명. 손들기·관리자 음소거·끝내기·통화 링크 |
| 라이브 스트림 `LiveStream`·녹음 | 🟡 | 채널 음성 채팅(새 참가자 음소거·손들기), 녹음은 녹음하는 사람 기기에만. RTMP 송출·영상 녹화·예약 🔴 |
| 화면 공유 | 🟡 | PC: `java.awt.Robot` 화면 → 영상. 안드로이드 MediaProjection 미작성 |
| TURN 중계 자격 증명 | ✅ | `GET /v1/calls/ice`(coturn REST 방식 HMAC, 무작위 이름), `deploy/coturn/turnserver.conf`. 엔진 TURN 클라이언트 연결 코드 있음, 실제 coturn과는 이 컨테이너에서 미검증 |

## 7. 스토리 `Story*`

| 항목 | 상태 | 메모 |
|---|---|---|
| 올리기·보기·공개 범위·하이라이트·반응 | ✅ | 끝단 암호화(PROTOCOL.md 8.17): 키는 허용된 1:1 대화로만, 서버는 만료되는 암호문만. 동영상 재생·위젯·번역 🟡 (PARITY_SCREENS 45장) |

## 8. 봇·미니앱

| 항목 | 상태 | 메모 |
|---|---|---|
| 봇 만들기·관리 | ✅ | 정원사(@gardenerbot), 기준 앱의 봇 관리 봇 역할 |
| 봇 버튼 | ✅ | 인라인 버튼 종류 전부(콜백·링크·로그인 링크·인라인 전환 3종·복사·게임·미니앱) + 모서리 아이콘(`BotButton.java:217-238`), `BotKeyboards.kt` `BotInlineButtons` |
| 답장 키보드 `BotKeyboardView`·키보드 단추·ForceReply | ✅ | 크기 맞춤/한 번만/계속/자리표시 글/선택 대상, 요청 단추(사용자·대화·연락처 카드·위치·투표·미니앱), 값은 `BotKeyboardView.java`·`ChatActivityEnterView.java`; `BotKeyboardPanel`, `BotKeyboardToggle` |
| 인라인 봇 `InlineBots` | ✅ | "@봇 질의" → 봇에게만 끝단 암호화(`bot_kit.rs`), 결과 목록/격자(`ContextLinkCell` 치수, `BotSwitchCell`), "via @봇", 자리표시 글·위치·고른 결과 알림(`/setinline*`) |
| 게임 `TL_messageMediaGame`·주사위 `TL_messageMediaDice` | ✅ | 게임 메시지·Play 단추(URL은 미니앱 화면 전까지 시스템 브라우저)·점수 줄, 주사위 6종(값은 서버 서명) |
| 미니앱 `WebApp` | ✅ | W-miniapp: 시트(머리줄·⋯ 메뉴·아래 버튼 2개)·다리 203/203·initData 서명(서버 Ed25519)·Cloud/Device/SecureStorage·HPKE 봉인 답·via @봇, 띄우기 8가지 전부(메뉴 버튼·인라인/키보드 web_app 버튼·인라인 모드 버튼·직접 링크·메인 앱·첨부 메뉴 `/setattach`·가입 요청), 게임 URL도 미니앱 화면에서. PC JavaFX WebView, 안드로이드 WebView(컴파일 미확인) (`docs/BOTFATHER_SPEC.md` 5.2) |
| 봇 결제 | 💰 | |

## 9. 돈 관련 (정원 결정 필요, 변호사 확인 필요)

프리미엄, 스타, 선물·선물 되팔기, 지갑, 결제, 부스트·경품, 채널 수익·광고, 유료 메시지,
제휴(어필리에이트), 아이디 경매(수집품). 규칙 5(포인트는 사람 사이로 안 옮김)와 충돌하는
것(선물·스타 주고받기·되팔기)은 정원이 규칙을 바꾸기 전엔 만들지 않는다.

## 10. 계정·기타

| 항목 | 상태 | 메모 |
|---|---|---|
| 여러 계정 | ✅ | 계정마다 따로 암호화된 프로필·모델(`Accounts.kt`), 3개(프리미엄 4개), 프로필 탭 길게 → 계정 바꾸기, 설정·계정 화면 목록, 계정 추가, 계정별 알림 이름·"모든 계정", 같은 잠금 문장이면 함께 열림 |
| QR 로그인(기기 연결) | ✅ | |
| 대화 가져오기·내보내기 | 🟡 | 내보내기 ✅ |
| 패스포트 `TelegramPassport` | ⛔ | 신분증 보관은 범위 밖 |
| 근처 사람 | ⛔ | 기준 앱에서도 없어짐 |
| 이름 색·프로필 색·이모지 상태 | 🔴 | 기준 앱에선 프리미엄 일부 |
| 테마 만들기·공유 | 🔴 | |

## 11. 규모: 일반 그룹 → 슈퍼그룹 → 방송 그룹, 채널 구독자

기준 앱(`ActionMigrateFromGroup`, `Gigagroup*`, `BroadcastGroup*`):
일반 그룹 최대 200명 → "슈퍼그룹으로 올리기"(관리 기록·느린 모드·주제 등 생김) → 슈퍼그룹 최대 20만 명
→ 한도에 닿으면 "방송 그룹"으로 바꾸기 제안(관리자만 글쓰기, 되돌릴 수 없음). 채널 구독자는 무제한, 구독자 수 표시.

| 항목 | 상태 | 메모 |
|---|---|---|
| 일반 그룹(작은 그룹) | ✅ | MLS 그룹, 모두 같은 키 |
| 슈퍼그룹으로 올리기 + "올렸어요" 줄 `ActionMigrateFromGroup` | 🔴 | 우리는 같은 MLS 그룹에서 "큰 그룹" 설정을 켜는 방식(그룹 ID 유지). 기능 묶음(관리 기록·느린 모드·주제·멤버 숨기기)이 이때 열림 |
| 큰 그룹 인원 한도 | 🟡 | 실측 2,000명까지(`docs/BENCHMARKS.md`). 1만·5만·20만 실측 후 한도 정함 |
| 방송 그룹으로 바꾸기 `BroadcastGroupConvert` | 🔴 | 관리자만 글쓰기 + 되돌릴 수 없음 확인 대화상자 |
| 비공개 채널 구독자 한도 | 🟡 | 지금 1,000명(`MAX_CHANNEL_MEMBERS`). 구독자 가입은 MLS 외부 가입(RFC 9420 external commit)으로 관리자가 온라인 아니어도 되게 → 한도 올림 |
| 공개 채널 구독자 | ✅ | 서버 평문 공간이라 무제한 |
| 구독자 수·멤버 수 표시 `ChannelSubscribers` | ✅ | |
| 한도 도달 안내 `LimitReached*` | 🔴 | 폴더 수·폴더 안 대화 수·고정 수 한도와 안내 |

## 12. 미디어 올리기

| 항목 | 상태 | 메모 |
|---|---|---|
| 파일 한 개 최대 | ✅ | 2 GiB(`attachment.rs` MAX_FILE), 서버 설정 `MAX_ATTACHMENT_BYTES`. 기준 앱은 2 GB(유료 4 GB) |
| 끊겨도 이어 올리기·멈춤 | ✅ | |
| 사진 압축 보내기 / 원본 파일로 보내기 | 🟡 | 다시 인코딩(위치정보 제거) ✅, "파일로 보내기" 고르기 🔴 |
| 앨범(최대 10개 묶음) `sendMediaGroup` | 🔴 | |
| 영상 보내기·미리보기·스트리밍 재생 | 🔴 | 파일로만 감 |
| 음악(제목·가수·앨범 그림) | 🔴 | |
| 사진·영상 품질 고르기 | 🔴 | |
| 캡션 | 🔴 | |
| 가림 처리한 미디어(스포일러) | 🔴 | |
| 올리는 중 미리보기 줄 | ✅ | 진행 막대 |

## 13. 봇 API (기준 앱 Bot API 대조)

기준: 공개 문서 core.telegram.org/bots/api 메서드 194개(2026-11-29 받음). 우리 게이트웨이는 `docs/BOT_GATEWAY.md`.
같은 이름·같은 인자로 맞추면 기존 봇 라이브러리를 주소만 바꿔 쓸 수 있다(목표). ✅ = 지금 있음 (**116 / 194**, 2026-11-29 W-bots 110 + W-miniapp 6: answerWebAppQuery, savePreparedInlineMessage, savePreparedKeyboardButton, sendChatJoinRequestWebApp, answerChatJoinRequestQuery, setUserEmojiStatus — `crates/tree-bot-gateway/src/webapp.rs`, 테스트 `tests/webapp.rs`).
- answerWebAppQuery: 서버가 대화에 넣지 않음(대화 키 없음) — 결과를 연 기기에 HPKE로 봉인해 주고 그 기기가 MLS로 "via @봇" 메시지를 보냄. 반환 SentWebAppMessage는 `{}`. user_id는 계정 id(멤버 id도 받아 계정으로 바꿈).
게이트웨이 `crates/tree-bot-gateway/src/{lib,myself,messages,form}.rs`, 서버 `crates/tree-server/src/bot_api.rs` + `migrations/0019_bot_api.sql`
(봇 자신 메서드는 BotFather와 같은 저장소 `bots::apply_profile`), 테스트 `crates/tree-bot-gateway/tests/bot_api.rs`, `crates/tree-server/tests/bots.rs`.

✅인데 기준과 다른 점(엔진 한도, 기준 문서 api.html과 대조):
- sendPoll: 선택지 2–10개(기준 1–12), 정답 1개만, 열림 5초–30일(기준 2628000초까지), description·media·버튼·답장 안 됨.
- sendLocation: live_period는 900·3600·28800초만(기준 60–86400·무기한), heading·proximity_alert_radius는 무시, 버튼·답장 안 됨. editMessageLiveLocation에서 live_period 바꾸기 안 됨.
- sendChatAction: `typing`만(나머지 10개 동작은 엔진에 신호가 없어 거절).
- editMessageText: 글·서식·버튼 다 바뀜, 인라인 메시지(inline_message_id) 없음.
- deleteMessage(s): 다른 사람 메시지는 `delete` 권한이 있을 때만. 기준은 1:1에서 받은 메시지도 지울 수 있음 → 엔진에서 1:1 권한 필요.
- setMessageReaction: 이모지 1개, 사용자 이모지·유료 반응 안 됨.
- setMyProfilePhoto: 정지 사진(.JPG)만, 움직이는 사진 거절.
- setMySettings: `can_connect_to_business` 켜기는 거절(⛔ 정원 결정 필요). 10.5에는 getMySettings가 없음 → getMe(BotFullInfo)로 읽음.
- W-bots(2026-11-29): 엔진 `crates/tree-client/src/bot_kit.rs`(버튼 종류 전부·답장 키보드·ForceReply·인라인 질의/결과·게임·주사위·장소), 게이트웨이 `rich.rs`·`markup.rs`·`parse.rs`·`inline.rs`·`chats.rs`·`stickersets.rs`, 서버 `dice.rs`+`migrations/0030_dice.sql`, 테스트 `crates/tree-bot-gateway/tests/bot_kit.rs`, PC `BotKitTest`. 모두 끝단 암호화(서버는 글·질의·버튼 데이터·점수를 못 봄).
- 기준과 다른 점: sendContact는 전화번호 대신 계정(id·@아이디)을 받아 연락처 카드로 보냄(전화번호 없음). sendDice 값은 서버가 메시지 id에 서명해 정함(보내는 쪽이 못 고름; 여러 번 던져 고르기는 분당 30번 제한). 인라인 결과의 callback 버튼은 거절(봇이 없는 대화에서 누름이 봇에 못 감) — url·switch·copy 버튼은 됨. login_url은 그냥 링크로 열림(로그인 위젯 없음). 스티커는 정지 그림만, 마스크(setStickerMaskPosition) 거절. getForumTopicIconStickers는 빈 목록(주제 아이콘이 이모지).
- 아직 없음: setChatMemberTag, banChatSenderChat·unbanChatSenderChat(채널 이름으로 쓰기 없음), getChatShareThemeBackdrops, setChatStickerSet·deleteChatStickerSet, editMessageMedia, deleteMessageReaction·deleteAllMessageReactions, sendMessageDraft·ephemeral·rich 메시지(10.x 새 기능), sendLivePhoto, getUserProfileAudios, getUserPersonalChatMessages, 스토리 4개. sendChecklist·editMessageChecklist는 비즈니스 계정용(⛔). 관리 봇 4개(getManagedBotToken 등)는 사람만 봇을 만드는 우리 규칙 때문에 안 만듦. 미니앱 메서드는 다른 작업(WebView)이 만듦.

**메시지·미디어** (56): ✅getUpdates, ✅setWebhook, ✅deleteWebhook, ✅getWebhookInfo, ✅getMe, ✅sendMessage, ✅forwardMessage, ✅forwardMessages, ✅copyMessage, ✅copyMessages, ✅sendPhoto, sendLivePhoto, ✅sendAudio, ✅sendDocument, ✅sendVideo, ✅sendAnimation, ✅sendVoice, ✅sendVideoNote, ✅sendMediaGroup, ✅sendLocation, ✅sendVenue, ✅sendContact, ✅sendPoll, sendChecklist, ✅sendDice, sendMessageDraft, ✅sendChatAction, ✅setMessageReaction, ✅getUserProfilePhotos, getUserProfileAudios, ✅setUserEmojiStatus, ✅getFile, ✅pinChatMessage, ✅unpinChatMessage, ✅unpinAllChatMessages, getUserPersonalChatMessages, ✅answerCallbackQuery, ✅editMessageText, ✅editMessageCaption, editMessageMedia, ✅editMessageLiveLocation, ✅stopMessageLiveLocation, editMessageChecklist, ✅editMessageReplyMarkup, ✅stopPoll, editEphemeralMessageText, editEphemeralMessageMedia, editEphemeralMessageCaption, editEphemeralMessageReplyMarkup, ✅deleteMessage, ✅deleteMessages, deleteEphemeralMessage, deleteMessageReaction, deleteAllMessageReactions, sendRichMessage, sendRichMessageDraft

**연결** (2): ✅logOut, ✅close

**인라인·미니앱** (11): sendWidget, sendSharedWidget, ✅sendChatJoinRequestWebApp, answerWidgetQuery, answerGuestQuery, ✅answerWebAppQuery, ✅savePreparedInlineMessage, ✅savePreparedKeyboardButton, editMessageWidgetData, editSharedWidgetData, ✅answerInlineQuery

**💰/범위 밖** (44): sendPaidMedia, createChatSubscriptionInviteLink, editChatSubscriptionInviteLink, getUserChatBoosts, getBusinessConnection, getAvailableGifts, sendGift, giftPremiumSubscription, verifyUser, verifyChat, removeUserVerification, removeChatVerification, readBusinessMessage, deleteBusinessMessages, setBusinessAccountName, setBusinessAccountUsername, setBusinessAccountBio, setBusinessAccountProfilePhoto, removeBusinessAccountProfilePhoto, setBusinessAccountGiftSettings, getBusinessAccountStarBalance, transferBusinessAccountStars, getBusinessAccountGifts, getUserGifts, getChatGifts, getUniqueGift, convertGiftToStars, upgradeGift, transferGift, deleteBusinessAccountGift, approveSuggestedPost, declineSuggestedPost, sendInvoice, createInvoiceLink, answerShippingQuery, answerPreCheckoutQuery, getMyStarBalance, getStarTransactions, refundStarPayment, editUserStarSubscription, setPassportDataErrors, ✅sendGame, ✅setGameScore, ✅getGameHighScores

**채팅 관리** (28): ✅banChatMember, ✅unbanChatMember, ✅restrictChatMember, ✅promoteChatMember, ✅setChatAdministratorCustomTitle, setChatMemberTag, banChatSenderChat, unbanChatSenderChat, ✅setChatPermissions, ✅exportChatInviteLink, ✅createChatInviteLink, ✅editChatInviteLink, ✅revokeChatInviteLink, ✅approveChatJoinRequest, ✅declineChatJoinRequest, ✅answerChatJoinRequestQuery, ✅setChatPhoto, ✅deleteChatPhoto, ✅setChatTitle, ✅setChatDescription, ✅leaveChat, ✅getChat, ✅getChatAdministrators, ✅getChatMemberCount, ✅getChatMember, getChatShareThemeBackdrops, ✅setChatMenuButton, ✅getChatMenuButton

**스티커** (19): setChatStickerSet, deleteChatStickerSet, ✅getForumTopicIconStickers, ✅sendSticker, ✅getStickerSet, ✅getCustomEmojiStickers, ✅uploadStickerFile, ✅createNewStickerSet, ✅addStickerToSet, ✅setStickerPositionInSet, ✅deleteStickerFromSet, ✅replaceStickerInSet, ✅setStickerEmojiList, ✅setStickerKeywords, setStickerMaskPosition, ✅setStickerSetTitle, ✅setStickerSetThumbnail, ✅setCustomEmojiStickerSetThumbnail, ✅deleteStickerSet

**주제** (12): ✅createForumTopic, ✅editForumTopic, ✅closeForumTopic, ✅reopenForumTopic, ✅deleteForumTopic, ✅unpinAllForumTopicMessages, ✅editGeneralForumTopic, ✅closeGeneralForumTopic, ✅reopenGeneralForumTopic, ✅hideGeneralForumTopic, ✅unhideGeneralForumTopic, ✅unpinAllGeneralForumTopicMessages

**봇 자신** (18): getManagedBotToken, replaceManagedBotToken, getManagedBotAccessSettings, setManagedBotAccessSettings, ✅setMySettings, ✅setMyCommands, ✅deleteMyCommands, ✅getMyCommands, ✅setMyName, ✅getMyName, ✅setMyDescription, ✅getMyDescription, ✅setMyShortDescription, ✅getMyShortDescription, ✅setMyProfilePhoto, ✅removeMyProfilePhoto, ✅setMyDefaultAdministratorRights, ✅getMyDefaultAdministratorRights

**스토리** (4): postStory, repostStory, editStory, deleteStory

## 14. Secretgram 프리미엄 (기준 앱 `PremiumPreview*` 대조)

정원 요청(2026-11-29): 자체 프리미엄 결제를 만들고, 인용(답장) 색·이모지 등을 바꿀 수 있게.
돈은 사용자 → 회사 구독이라 규칙 5(사람 사이 포인트 이동 금지)와 충돌하지 않음. 스토어 결제(구글 플레이 결제 등)와
환불·청약철회·가격 표시는 변호사 확인 필요.

설계: 서버가 결제를 확인하면 "계정 X는 T까지 프리미엄"에 **서버 서명**을 해 준다(개인정보는 계정 id와 기한뿐).
앱은 이 서명을 MLS 안 프로필에 붙여 보내고, 받는 기기가 서버 공개키로 확인한다 → 서버가 대화 내용을 몰라도
남이 가짜로 프리미엄 꾸미기를 쓸 수 없다.

| 기준 앱 프리미엄 | 우리 | 메모 |
|---|---|---|
| 이름·프로필 색, 답장 배경 색과 로고 `PremiumPreviewProfileColor` | 🔴 → W-P | 답장(인용) 줄 색 + 배경 무늬 이모지 |
| 이모지 상태 `PremiumPreviewEmojiStatus` | 🔴 → W-P | 이름 옆 이모지, 기한 |
| 프로필 배지 `PremiumPreviewProfileBadge` | 🔴 → W-P | |
| 움직이는 이모지·이모지 팩 `PremiumPreviewEmoji` | 🔴 → W-E | 오픈 라이선스 세트(기준 앱 그림은 저작물이라 못 씀) |
| 프리미엄 스티커·고유 반응 | 🔴 → W-E | |
| 업로드 4 GB `PremiumPreviewUploads` | 🔴 → W-P | 서버 한도 계정별 |
| 한도 2배(폴더·고정·공개 링크) `PremiumPreviewLimits` | 🔴 → W-P | |
| 저장한 메시지 태그 `PremiumPreviewTags` | 🔴 | |
| 대화 폴더 태그 `PremiumPreviewFolderTags` | 🔴 | |
| 할 일 목록 `PremiumPreviewTodo` | 🔴 | 4장 할 일 목록과 같음 |
| 메시지 효과 `PremiumPreviewEffects` | 🔴 | |
| 양쪽 배경 `PremiumPreviewWallpaper` | 🔴 | |
| 앱 아이콘 고르기 `PremiumPreviewAppIcon` | 🔴 | |
| 음성→글자, 실시간 번역 | 🔴 | 기기 안에서만(6장) |
| 고급 대화 관리(자동 보관, 모르는 사람 숨기기) | 🟡 | 메시지 요청함·모르는 사람 막기는 무료로 있음 |
| 움직이는 프로필 사진 | 🔴 | |
| 광고 없음 | ⛔ | 우리는 광고가 없음 |
| 다운로드 속도 | ⛔ | 속도 제한 없음 |
| 유료 메시지 | 💰 | 사람 사이 돈 이동 → 규칙 5 |

## 넣는 순서 (W2부터)

1. W2 화면 점검: 모든 화면의 폰트·간격·겹침을 기준 앱과 대조해 고침(스크린샷 전부).
2. W3 대화방 빈칸: 인용 답장, 링크 미리보기, 앨범, 퀴즈·할 일, 연락처 보내기, 밑줄·링크 서식, 느린 모드, 메시지 자동 삭제 기본값.
3. W4 설정 빈칸: 알림과 소리 전체, 데이터와 저장공간 전체, 대화 배경·색 테마, 개인정보 세부(모두/연락처/아무도 + 예외), 소개·생일.
4. W5 목록: 여러 대화 선택, 밀어서 동작, 보관함 설정, 해시태그·날짜 검색, 공유 폴더.
5. W6 영상 메시지, 음성→글자(기기 안), 기기 안 번역.
6. W7 스토리(끝단 암호화).
7. W8 통화(1:1 → 그룹).
8. W9 미니앱·인라인 봇, 여러 계정, 패스키.
9. W10 규모: 큰 그룹 설정·방송 그룹·외부 가입 채널, 1만~20만 실측.
10. W11 미디어: 앨범·영상·음악·캡션·품질.
12. W-P 프리미엄: 서버 서명 구독, 이름·답장 색과 로고 이모지, 이모지 상태, 배지, 업로드·한도. 결제 연결은 변호사 확인 후.
13. W-E 이모지·움직이는 이모지·스티커·GIF 전부(오픈 라이선스 세트, 최근·즐겨찾기·검색). — 패널·최근·즐겨찾기·검색은 B3에서 됨, 움직이는 이모지·글 안 커스텀 이모지는 남음.
11. W12 봇 API: 13장의 💰 아닌 메서드 전부(메시지·미디어 → 채팅 관리 → 주제 → 스티커 → 봇 자신 → 인라인·미니앱).
