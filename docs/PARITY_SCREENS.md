# 기준 앱 화면별 대조표 (PARITY_SCREENS)

기준 앱(오픈소스 GPL 메신저, Android `TMessagesProj/src/main/java/org/telegram/ui/`)의 화면을
하나씩 열어 행·버튼·메뉴를 모두 적고, Secretgram 코드와 맞춰 본 표.
`docs/PARITY.md`(기능 단위 표)를 화면 단위로 쪼갠 짝 문서다.

- 근거: 기준 앱 소스(2026-11-29 받은 HEAD)와 `res/values/strings.xml`. 키는 `R.string.<키>`,
  영어 문구는 strings.xml 값 그대로(길면 줄임). 치수는 코드의 `dp(..)`, `setTextSize(..)`,
  `LayoutHelper.create*(..)` 값을 읽은 것.
- 우리 상태는 `apps/ui/src/main/kotlin/app/tree/ui/*.kt`, `apps/shared/src/main/kotlin/app/tree/shared/*.kt`,
  `apps/android/app/src/main/kotlin/app/tree/android/*.kt`, `crates/tree-ffi/src`, `crates/tree-core/src`를
  grep 해서 정했다(추측 안 함). 파일은 `ui/` 아래면 파일명만 적는다.
- 표시: ✅ 있음 · 🟡 일부/엔진에만 · 🔴 없음 · ⛔ 구조상 다르게(이유) · 💰 돈 관련(정원 결정, 변호사 확인 필요)
- 이 문서는 읽기 전용 조사 결과다. 기준 앱 코드를 옮겨 오면 GPL이 된다(CLAUDE.md 규칙 2):
  문구 키·치수·색 값은 사실(값)로 참고하고, 코드는 우리 것으로 새로 쓴다.

---

## 0. 공통 셀·치수 (모든 설정 화면이 쓰는 것)

| 기준 앱 셀 | 치수(코드) | 우리 대응 | 상태 |
|---|---|---|---|
| `SettingsActivity.SettingCell` (설정 첫 화면 행) | 높이 50dp(부제 있으면 60, mini 44). 아이콘 타일 28×28, 왼쪽 18dp, 모서리 10dp, 위→아래 그라데이션, 어두운 테마에서 테두리 1dp(`0x4dffffff→0→0x1affffff`). 흰 아이콘 24dp. 글자 16sp, 부제 13sp(위 4dp), 값 16sp 파란색, 오른쪽 20dp | `Components.kt` `SettingsRow`(50/60dp, 18dp, 16/13sp) + `IconTile`(28dp, r=10, 그라데이션, 테두리) | ✅ (아이콘 크기만 우리 20dp vs 24dp) |
| `IconBackgroundColors` | BLUE 1CA5ED→1488E1, BLUE_ALT 1CA5ED→1387E1, BLUE_DEEP 4F85F6→3568E8, BLUE_LIGHT 1BA4ED→1488E1, ORANGE F09F1B→E18A11, ORANGE_DEEP F28B31→E26314, GREEN 55CA47→27B434, RED F45255→DF3955, CYAN 32C0CE→1D9CC6, PURPLE C46EF4→9F55DF, GRAY 8699AA→6E8397. 프리미엄 B659FF→617CFF | `Theme.kt` `TreeColors.Tile*` + `tileBottom` | ✅ (폴더 타일: 기준 BLUE_ALT 1CA5ED, 우리 TileSky 1BA4ED — 1단계 차이) |
| `TextCell` (아이콘+글자 행) | 50dp(설정마다 48/60), 글자 16sp, 부제 13sp, 값 16sp, 글자 시작 71dp | `SettingsRow` | ✅ |
| `TextCheckCell` (스위치 행) | 50dp(설명 있으면 64), 16sp, 설명 13sp, 왼쪽 21dp | `SwitchRow` | 🟡 높이 50/60 고정 |
| `TextSettingsCell` | 50dp + 구분선 1px, 16sp, 값 16sp 오른쪽 | `SettingsRow(trailing)` | ✅ |
| `HeaderCell` (구역 제목) | 14sp 굵게, 파란색 `windowBackgroundWhiteBlueHeader`, 왼쪽 21dp, 위 7dp, 높이 ~40dp | `CardGroup(title)` titleSmall 15sp, 왼쪽 20dp | 🟡 1sp 차이 |
| `ShadowSectionCell` (구역 틈) | 12dp | `CardGroup` 바깥 6dp+6dp | ✅ |
| `TextInfoPrivacyCell` (구역 아래 설명) | 14sp, 회색, 위 10dp/아래 17dp, 왼쪽 21dp | `Caption` | 🟡 크기 확인 필요 |
| 메인 화면 바깥 배경 | 기준 앱 최신판은 둥근 유리(glass) 카드 묶음 + 둥근 하단 탭 | `CardGroup`(r=22dp, 가로 16dp) | ✅ 모양 같음 |

---

## 1. 하단 탭 `MainTabsActivity` / `MainTabsLayout`

| 항목 (키 = English) | 치수·동작 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 탭 1 `MainTabsChats` = "Chats" (안 읽음 수 배지) | 탭 막대 높이 `MAIN_TABS_HEIGHT`=56dp, 바깥 여백 8dp, 최대 폭 328+16dp, 모서리 28dp, 유리 배경 | ✅ (우리 높이 66dp, 좌우 22dp, 모서리 33dp → 🟡 치수 다름) | `AppRoot.kt` `FloatingTabBar`, `Tab.CHATS` |
| 탭 2 `MainTabsContacts` = "Contacts" | | ✅ | `Tab.CONTACTS` |
| 탭 3 `Settings` 또는 `MainTabsCalls` = "Calls" (사용자가 통화 탭을 켜면 3번 자리가 통화) | `GroupCallShowInMainTabs` "Show Calls Tab", `HideCallTab` "Hide Call Tab" | ✅ 통화 탭 켜면 설정 자리에 통화(MainTabsActivity.java:1111) | `Tab.CALLS`, `CallLogScreen` |
| 탭 4 `MainTabsProfile` = "Profile" (내 사진 동그라미 32dp, 선택 시 테두리 1.33dp) | | 🟡 아이콘만(사진 아님) | `Tab.PROFILE` |
| 대화 탭 길게 누르기 → 폴더 목록(`FilterAllChats` "All Chats" + 폴더) | 팝업 모서리 28dp, 그림자 6dp | ✅ (팝업 모양은 기본 메뉴) | `AppRoot.kt` `TabLongMenu` |
| 연락처 탭 길게 → `NewContact` "New Contact", `VoipChatRecentCalls` "Recent calls" | | ✅ 새 연락처(QR·아이디), 최근 통화 | `AppRoot.kt` `TabLongMenu` |
| 통화 탭 길게 → `GroupCallCreate2` "Create New Call", `HideCallTab` | | 🟡 `HideCallTab` ✅, 새 통화는 통화 기록 위 줄에서 | `TabLongMenu` |
| 프로필 탭 길게 → 계정 목록 + `AddAccount` "Add Account" | 230×48 행, 사진 32(선택 1.33dp 테두리·0.833배), 이름 16sp, 팝업 모서리 28 (`MainTabsActivity.openAccountSelector` 622-750), 힌트 `SwitchAccountHint` 3번(1180-1207) | ✅ 계정 바꾸기·계정 추가·한도 시트(3개, 프리미엄 4개), 잠긴 계정은 잠금 문장 창 | `AccountsUi.kt` `AccountSelector`, `Accounts.kt` |

---

## 2. 설정 첫 화면 `SettingsActivity`

머리: 사진 90dp(동그라미, 누르면 크게), 카메라 버튼 32dp(안쪽 30dp 파란 원), 이름 22sp, 아래 줄 13sp(전화번호·@아이디),
위쪽 영역 188dp. 액션바: 검색 `Search`, QR(`QrCode`), 더보기 → `LogOut` "Log out". 맨 아래 버전 14sp(`TelegramVersion`).

| 순서 | 항목 (키 = English) / 부제 키 | 타일 색 | 우리 상태 | 우리 위치 |
|---|---|---|---|---|
| 머리 | 사진·이름·전화·아이디, 카메라 버튼, 이모지 상태 | — | ✅ 큰 머리(사진 90dp 가운데, 카메라 32dp, 이름 22sp, @아이디 13sp, `SettingsActivity.java:370-457`), 이모지 상태 🔴, 전화 ⛔ | `SettingsExtras.kt` `SettingsTop` |
| 액션바 | 설정 검색(`SettingsFaqSearchTitle`, `SettingsRecent` "Recent searches", `SettingsNoResults`) | — | ✅ 이름으로 모든 설정 찾기 + 경로("설정 > 대화 설정"), 최근 검색, 결과 없음. FAQ 웹 검색은 ⛔(웹 FAQ 없음) | `SettingsExtras.kt` `settingsIndex`, `SettingsSearchResults` |
| 액션바 | QR 코드 / 로그아웃 | — | ✅ 왼쪽 QR(프로필 탭으로), ⋮ → 로그아웃 | `SettingsExtras.kt` `SettingsTop` |
| 제안 카드 | `GraceSuggestionTitle`, `CheckPhoneNumber`, `YourPasswordHeader` | — | `YourPasswordHeader` ✅(2단계 비밀번호를 30일마다 확인 — 주기는 기준 서버가 정해서 기준 소스에 없음, 우리 값), `CheckPhoneNumber` ⛔ 전화 없음, `GraceSuggestion` 💰 | `TwoStepUi.kt` `PasswordSuggestionCard` |
| 계정 목록 | `SettingsAccounts` "Accounts" | — | ✅ 다른 계정 48dp 행(사진 28·이름 15 굵게·안 읽음 수·화살표, `SettingsActivity.AccountCell` 1095-1265) | `AccountsUi.kt` `SettingsAccountsGroup` |
| 1 | `SettingsAccount` "Account" / `SettingsAccountInfo` | BLUE | ✅ | `AccountPage` |
| 2 | `SettingsChat` "Chat Settings" / `SettingsChatInfo` | ORANGE | ✅ | `"chats"` → `LookPage` |
| 3 | `SettingsPrivacySecurity` "Privacy and Security" | GREEN | ✅ | `"privacy"` |
| 4 | `SettingsNotifications` "Notifications and Sounds" | RED | ✅ 11~13장 (B5) | `NotificationSettings.kt` |
| 5 | `SettingsData` "Data and Storage" | BLUE_DEEP | ✅(내용 빈약, 25장) | `"data"` |
| 6 | `SettingsFolders` "Chat Folders" | BLUE_ALT | ✅ | `"folders"` |
| 7 | `SettingsDevices` "Devices" | CYAN | ✅ | `DevicesPage` |
| 8 | `SettingsPowerSaving` "Power Saving" | ORANGE_DEEP | 🟡 스위치 1개 | `LookSettings.kt` `PowerPage` |
| 9 | `SettingsLanguage` "Language" / 현재 언어 이름 | PURPLE | ✅ | `LanguagePage` |
| 돈 | `TelegramPremium` (B659FF→617CFF), `TelegramStars` (EFA612→E77512), `GramEarnings`, `TelegramBusiness` (F45255), `SendAGift` (F38B31), `WalletAttachMoney` | — | 💰 | |
| 도움말 머리 | `SettingsHelp` "Help" | — | ✅ | |
| 도움 1 | `AskAQuestion` "Ask a Question" | ORANGE | ✅ 정원사로 | |
| 도움 2 | `TelegramFAQ` "… FAQ" (웹) | BLUE_LIGHT | ✅ 앱 안 | `HelpPage("faq")` |
| 도움 3 | `TelegramFeatures` "… Features" (웹) | PURPLE | ✅ 앱 안 | `HelpPage("features")` |
| 도움 4 | `PrivacyPolicy` "Privacy Policy" | GREEN | 🟡 초안(변호사 확인 필요) | `HelpPage("policy")` |
| 실험 | `RoundVideoSettings`, `AudioRecorderSettings`, `HeaderSettings` (베타만) | — | 🔴(베타 전용이라 낮음) | |
| 우리만 | 고스트 모드, 공개 공간, 정원사, 고급: 모든 설정 | — | ✅ 추가 | `SettingsHome` |

---

## 3. 계정 화면 `UserInfoActivity` (+ `ChangeNameActivity`, `ChangeBioActivity`, `ChangeUsernameActivity`)

| 항목 (키 = English) | 메모 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 머리 `EditProfileName` "Your name" + 입력 `EditProfileFirstName` "First name", `EditProfileLastName` "Last name" | `UserInfoActivity.fillItems` 341-451 (제목 `EditAccountInfo2` "Account", Save 버튼, 나가면 저장 107-109). 이름 64자 | ✅ 이름·성 고치기, 모든 대화에 새 이름 (엔진 `account.rs` `set_my_profile`, 내 기기끼리 동기화 `profile/me`) | `AccountScreens.kt` `EditAccountScreen` |
| 소개 `EditProfileBioHint2` "Bio", 설명 `EditProfileBioInfo2` "A few words about you." + 공개 범위 링크 `EditProfileBioInfoEveryone/Contacts/Nobody…` | 길이 한도 `aboutLengthLimitDefault`=70 (프리미엄 140, MessagesController 1664-1665) | ✅ 남은 글자 수, 공개 범위 문장·링크(`updateBioInfo` 116-210). 소개는 `profile` 메시지의 `about`(옛 앱은 무시)으로 규칙이 허락한 대화에만 | `EditAccountScreen`, `account.rs` |
| 머리 `EditAccountInfoHeader` "Your Info" | | ✅ | `EditAccountScreen` |
| 전화 (GREEN) `TapToChangePhone` | | ⛔ 전화번호 없음 | |
| 아이디 (ORANGE) `Username` / `AddUsername` "Add Username" | `ChangeUsernameActivity`: `SetUsernameHeader`, `UsernameHelp`, `UsernameHelpLink` "This link opens a chat with you", 검사 문구 `UsernameInvalid*`, `UsernameAvailable`, `UsernameChecking`, `UsernameInUse`, 여러 아이디 순서 `UsernamesProfileHeader`, 켬/끔 `UsernameActivateLink`/`UsernameDeactivateLink` | 🟡 행 ✅, 아이디 화면(머리·입력·도움말·형식 검사 문구 `UsernameInvalid*` 2076-2080) ✅, 쓸 수 있는지 실시간 확인·여러 아이디 🔴(서버가 해시만 앎) | `AccountScreens.kt` `UsernameScreen` |
| 생일 (BLUE) `ContactBirthday` / `AddBirthday`, `EditProfileBirthdayTitle` "Date of Birth" | 고르기 창 `AlertsCreator.createBirthdayPickerDialog` 5003-5280 (일·월·연 3칸, 연 "—"=숨김, 149년 전까지, 공개 범위 문장, Save 48dp·Remove) | ✅ 연 없이도, 공개 범위 문장(`EditProfileBirthdayInfoContacts`/`EditProfileBirthdayInfo`) + 생일 규칙 화면 | `AccountScreens.kt` `BirthdayPicker`, `account.rs` |
| 개인 채널 `EditProfileChannelTitle` "Personal channel" | | 🔴 | |
| 영업시간·위치 `EditProfileHours`, `EditProfileLocation` | 비즈니스 | 💰 | |
| 자동 응답 봇 `EditProfileChatAutomation` | | 🔴(봇 게이트웨이로 가능) | |
| `AddAccount` "Add Account", `SettingsAccounts` 목록 | `UserInfoActivity.fillItems` 422-447 + `AddAccountInfo1/2` | ✅ 계정 추가(파랑) → 가입/연결 화면(뒤로 가기), 다른 계정 목록, 프리미엄 안내 문장, 로그아웃(빨강) | `AccountsUi.kt` `AccountListAndLogout` |
| `LogOut` "Log out" (빨강) | `LogoutActivity`: `AlternativeOptions`, `AddAnotherAccount`, `SetPasscode`, `ClearCache`, `ChangePhoneNumber`, `AreYouSureLogout` | ✅ 다른 방법(앱 잠금·캐시 지우기·문의) + 로그아웃 + 확인 창. 로그아웃 = 이 기기에서 프로필 닫기(잠금 문장으로 다시 열림). `AddAnotherAccount` ✅(맨 위, `LogoutActivity.java:81`), 로그아웃하면 다음 계정으로, 전화번호 바꾸기 ⛔ | `SettingsExtras.kt` `LogoutPage`, `AppModel.logOut` |
| (우리만) 복구 문구 만들기·끄기, 계정 ID, 계정 삭제 | | ✅ | `AccountPage` |

---

## 4. 대화 설정 `ThemeActivity(THEME_TYPE_BASIC)`

행 순서(updateRows, `ThemeActivity.java:765-818`): 글자 크기 → 배경 → 내 색 → 테마 → 말풍선 모서리 → 대화 목록 모양 → 앱 아이콘 → 밀기 동작 → 밤 모드 → 브라우저 → 애니메이션 → 스티커 → 미디어와 소리 → 기타.
구현: `ChatThemeSettings.kt` (2026-11-29, 웨이브 B7). 테마 색은 `Themes.kt` → `Theme.kt` `TreeTheme(theme, accent)`로 흐름.

| 항목 (키 = English) | 치수·값 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| `TextSizeHeader` "Message text size" + 미리보기 + 슬라이더(값 숫자 16sp, 오른쪽 39dp) | 12~30, 기본 16 (`TextSizeCell`) | ✅ 12~30 슬라이더 + 숫자, 미리보기(`ThemePreviewMessagesCell`: Bob Harris 답장 + 두 말풍선)가 바로 바뀜. 메시지 글자만 바뀜(`Theme.java:8133-8136`, 이름·답장 = (2×크기+10)/3). 예전 앱 전체 배율(textScale)은 처음 한 번 메시지 크기로 옮겨짐 | `TgSlider`, `PreviewMessages`, `Theme.kt` `LocalMessageSize` |
| `ChangeChatBackground` "Change Chat Background" (파란 글자, 48dp) → `WallpapersListActivity` | | ✅ | `Wallpapers.kt` |
| `ChangeUserNameColor` "Change Your Color" → `PeerColorActivity` | | 🟡 행 ✅ → 우리 프리미엄 화면(이름 색), `PeerColorActivity` 자체는 4.3 🔴 | |
| `ColorTheme` "Color theme" / 테마 카드(76×97, 높이 148dp) + 강조색 원(62dp) | 테마: Classic(Blue)/Day/Dark(Dark Blue)/Night/Arctic, 강조색 `Theme.java:3979-4115` | ✅ 기본 테마 5개(각 `.attheme` 색) + 강조색 전부(`changeColorAccent`·`fillAccentColors` 계산법), `Switch to Night/Day Mode`, `Browse Themes` 화면(미리보기+테마+강조색). 기준 앱 이 자리의 서버 이모지 테마 목록은 ⛔(서버 테마 없음) → 대신 기본 테마 카드. 테마마다 다른 기본 배경은 🟡(낮·밤 기본 배경 하나씩). Dark Blue/Night 기본 강조의 4색 그라데이션 말풍선(`Theme.java:1806-1811`)은 🟡: 말풍선이 한 색이라 테마 파일 색 유지 | `ThemeCards`, `AccentRow`, `BrowseThemesPage`, `Themes.kt` |
| `BuildMyOwnTheme`, `EditCurrentTheme`, `CreateNewTheme`, 메뉴 `ShareTheme`, `EditThemeColors`, `CreateNewThemeMenu`, `ThemeResetToDefaults` | | 🔴 테마 편집기·내보내기 없음 | |
| `BubbleRadius` "Message corners" 슬라이더 | 0~17, 기본 17 | ✅ `Look.bubbleRadius` → `Dims.bubbleRadius` → `BubbleShape` | `TgSlider` |
| `ChatList` "Chat list view": `ChatListDefault` "Two lines" / `ChatListExpanded` "Three lines" | 행 70dp / 76dp | ✅ 그림 둘(`ChatListCell` 74dp 상자·라디오 22dp), 세 줄 = 76dp·사진 56dp·미리보기 2줄 | `ChatListViewPicker`, `ChatList.kt` `ChatRow` |
| `AppIcon` "App Icon" 선택 | | 🔴 우리 아이콘이 하나뿐 + 안드로이드 activity-alias 필요(여기서 빌드 불가) | |
| `ChatListSwipeGesture` "Chat list swipe gesture" + `ChatListSwipeGestureInfo` | | ✅ 6가지 + 설명. "Change Folder"는 기준대로 목록을 옆으로 밀어 폴더 탭 넘기기(폴더 없으면 보관) | `SwipeSettingCard`, `ChatList.kt` `folderPaging` |
| `AutoNightTheme` "Auto-Night Mode" (값 "Adaptive Night"/"Off" + 스위치) → 밤 모드 화면 | | ✅ (스위치 켜기 = 기준은 Adaptive; 밝기 센서 없는 기기는 System Default) | `nightValue`, `NightModePage` |
| `InappBrowser` "In-App Browser" | | 🔴 앱 안 브라우저 없음(링크는 기기 브라우저) | |
| `LiteMode` "Animations" / `LiteModeInfo` (60dp) → 절전 화면 | | ✅ 행 + 설명 (절전 화면 내용은 21장) | `PowerPage` |
| `StickersName` "Stickers" / `StickersNameInfo2` "Manage stickers, emoji and reactions" → `StickersActivity` | | 🟡 행 ✅ → `Route.Settings("stickers")`(화면은 다른 작업자, 23장) | |
| 머리 `MediaAndSoundSettings`: `NextMediaTap`, `RaiseToListen`, `RaiseToSpeak`, `PauseMusicOnRecord`, `PauseMusicOnMedia`, `MicrophoneForVoiceMessages` | | 🔴 모두 안드로이드 센서·오디오 포커스·블루투스 기능이라 공용 UI에서 못 함(안드로이드 빌드 필요). 미디어 다음 넘기기는 사진 보기 화면 없음 | |
| 머리 `OtherSettings`: `DirectShare`, `ShowSensitiveContent`, `SendByEnter`, `DistanceUnits` | | 🟡 Enter로 보내기(PC) ✅, 거리 단위(자동/킬로미터/마일) ✅ 저장 — 위치 메시지에 거리 표시가 아직 없어 쓰는 곳 없음. Direct Share 🔴(안드로이드 공유 대상), 18+ ⛔(서버 콘텐츠 설정 없음) | `ChatThemeSettings` |
| (우리만) 배경 무늬, 촘촘하게 보기, 이모지 크게 보기, 밀어서 답장 | 기준 앱: 이모지 크게 = `StickersActivity` `LargeEmoji`, 밀어서 답장은 항상 켜짐 | ✅ 기준 행 아래 "Secretgram" 묶음 | `LookPage`, `ChatHandlingCard` |

### 4.1 밤 모드 `ThemeActivity(THEME_TYPE_NIGHT)`
| 항목 | 우리 상태 |
|---|---|
| `AutoNightDisabled` Disabled / `AutoNightScheduled` Scheduled / `AutoNightAdaptive` Adaptive / `AutoNightSystemDefault` System Default | ✅ 넷 다 (`Look.nightMode`, `Look.isNight` = `Theme.needSwitchToTheme`). 테마를 직접 고르면 자동 밤 모드 꺼짐 + 알림(`turnOffAutoNight`) |
| 예약: `AutoNightSchedule`, `AutoNightLocation` "Use Local Sunset & Sunrise", `AutoNightFrom`, `AutoNightTo`, `AutoNightUpdateLocation` | ✅ 시작·끝(시간 고르기, 기본 22:00–08:00), 일몰·일출(기기 위치 한 번 → `SunTimes.kt`, 설명 `AutoNightUpdateLocationInfo`에 시각). 🟡 도시 이름 대신 좌표(지오코더 없음), PC는 위치 없음 |
| 밝기: `AutoNightBrightness` "Brightness threshold", `AutoNightBrightnessInfo` | 🟡 슬라이더·설명·판정 ✅, 밝기 센서 값은 `TreePlatform.ambientLight`로 받게 해 둠 — 안드로이드 쪽 센서 연결 🔴(여기서 안드로이드 빌드 불가) |
| `AutoNightPreferred` "Preferred night theme" | ✅ 어두운 테마 둘(Dark, Night) + 강조색 |

### 4.2 배경 `WallpapersListActivity` / 대화별 테마 `ChatThemeBottomSheet`
| 항목 | 우리 상태 |
|---|---|
| 대화 설정 → "대화 배경 바꾸기" `ChangeChatBackground` → `ChatBackground` 목록: `SelectFromGallery`, `SetColor`, 격자(3칸·높이 180·간격 3·바깥 모서리 16·고른 것 체크 40), `ResetChatBackgrounds`+설명+확인 창 | ✅ `Wallpapers.kt` `WallpapersScreen` (2026-11-29). 격자 = 기본 배경 + 기준 앱 테마 배경 전부(낮 "Blue" 15개, 밤 "Dark Blue" 17개, `Theme.java:3988-4024`의 색·회전·진하기). 기준 앱 서버 배경(사진·무늬 그림)은 그 회사 그림이라 🚫, 무늬는 우리 것 4개 |
| "Set a color" 격자 (낮/밤 36개: 4색 9 + 단색 26 + 검정) | ✅ `WallpapersListActivity.java:153-228` 값 그대로 |
| 4색 움직이는 그라데이션 (60×80 계산, 회오리, 메시지 보내면 한 칸 이동 500ms) | ✅ `image.cpp:1075-1211` 계산법 그대로 (`motionGradient`) |
| 기본 배경: 낮 `#DBDDBB/#6BA587/#D5D88D/#88B884` 진하기 34, 밤("Night" 테마) `#6C7FA6/#2E344B/#7874A7/#333258` 진하기 −57(검정 위에 무늬로만 보이는 보라·파랑) | ✅ `Theme.java:9833, 1806-1816` |
| 미리보기 `ThemePreviewActivity`: 칩(사진: 흐리게·움직임 / 색: 색·무늬·움직임, 32 높이), ⟳ 버튼, 무늬 고르기(100 높이)+진하기(밤 4색은 −1…1), 색 4개까지, "배경 설정" / "나에게 적용" / "나와 %s에게 적용"(프리미엄 아니면 자물쇠) | ✅ (색 고르기는 팔레트에서, 기준 앱의 자유 색 휠은 🔴) |
| 대화별 배경 + 상대에게도 적용(프리미엄 "Wallpaper for Both Sides") | ✅ 엔진 `wallpaper.rs`: 나만=기기에, 둘 다=끝단 암호화로 상대에게, 상대 화면엔 보낸 사람 프리미엄 서명이 맞을 때만. 대화 정보 → "배경 설정" (`SetWallpapers`) |
| 대화 안 테마 시트 `ChatThemeBottomSheet`(서버 이모지 테마 목록) | 🔴 서버 테마 목록 없음 → 대신 대화 정보 "배경 설정"이 같은 배경 목록을 엶. 서비스 메시지 "새 배경을 설정했어요" 🔴 |
| 사진 배경 "움직임"(기울기 센서 시차), 흐리게 | 🟡 흐리게 ✅, 움직임은 설정만 저장(센서 시차 🔴) |
| `SearchByColor` 색으로 찾기 | 🔴 (서버 배경 목록이 없어서 찾을 대상이 없음) |

### 4.3 내 색 `PeerColorActivity` (이름 색·프로필 색)
| 항목 | 값 | 우리 상태 |
|---|---|---|
| 탭 `UserColorTabName` Name / `UserColorTabProfile` Profile | | 🔴 |
| 이름 색 7개 기본(`avatar_nameInMessage*`: Red CC5049, Orange D67722, Violet 955CDB, Green 40A920, Cyan 309EBA, Blue 368AD1, Pink C7508B) + 2·3색 줄무늬(프리미엄) | | 🔴 (그룹 이름 색은 아바타 바탕색 `TreeColors.Avatars`로 칠함 → 기준 앱 이름 색과 다름) |
| `UserReplyIcon` "Add Icons to Replies" (커스텀 이모지 무늬) / `UserProfileIcon` "Add Icons to Profile" | 프리미엄 | 🔴 |
| `UserColorApply` "Apply Style", `UserProfileColorReset` "Reset Profile Color", 선물 모양 `UserProfileCollectibleHeader` | 💰 일부 | 🔴 |

---

## 5. 개인정보와 보안 `PrivacySettingsActivity`

| 구역 / 순서 | 항목 (키 = English) | 아이콘 | 우리 상태 | 우리 위치 |
|---|---|---|---|---|
| 보안 `SecurityTitle` | `TwoStepVerification` "Two-Step Verification" (맨 위, `PrivacySettingsActivity.java:728-731`) | msg2_permissions | ✅ 켬/끔 → 8장 | `AccountScreens.kt`, `TwoStepUi.kt` |
| | `AutoDeleteMessages` "Auto-Delete Messages" → 9장 | msg2_autodelete | ✅ 값(끔/1주…) | `AccountScreens.kt` `PrivacySettingsBody` |
| | `Passcode` "Passcode Lock" → 6장 | | ✅ 앱 잠금 | `SecurityBlock`, android `DeviceScreens.kt` `AppLockSettings` |
| | `Passkey` "Passkeys" → `PasskeysActivity` (`PasskeyAdd`, `PasskeyTopInfo`, `PasskeyDeleteTitle`) | | ✅ 시스템 패스키 관리자가 있을 때만(기준과 같음 :732) → 8장. 안드로이드 코드 미검증(SDK 없음) | `PasskeysUi.kt` |
| | 로그인 이메일 `EmailLogin…` | | ⛔ | |
| | `BlockedUsers` "Blocked Users" → `PrivacyUsersActivity` | msg2_block2 | ✅ 값(없음/수), 화면(사용자 차단·`BlockedUsersInfo`·목록·차단 해제) | `AccountScreens.kt` `BlockedUsersScreen` |
| | `SessionsTitle` "Active Sessions" (+ `SessionsSettingsInfo`) | msg2_devices | ✅ 기기 수 + 설명, 기기 화면 | `PrivacySettingsBody`, `DevicesPage` |
| 개인정보 `PrivacyTitle` | `PrivacyPhone` "Phone Number" | | ⛔ | |
| | `PrivacyLastSeen` "Last Seen & Online" | | ✅ 모두/연락처/아무도 + 예외, 값 `formatRulesString`(880-1010) "My Contacts (-1, +2)" | `PrivacySettingsBody` → 6장, `user.last_seen` + `account.rs` |
| | `PrivacyProfilePhoto` "Profile Photo" | | ✅ + 예외 | `user.profile_photo_visibility` + `account.rs` |
| | `PrivacyForwards` "Forwarded Messages" | | 🟡 행·화면 ✅, "아무도"로 고정(우리 전달은 보낸 사람 이름을 절대 안 붙임, `forward.rs`) | 6장 |
| | `Calls` "Calls" | | ✅ 전달된 메시지 다음 (PrivacySettingsActivity.java:756) | `AccountPrivacy.KINDS` |
| | `PrivacyVoiceMessages` "Voice Messages" | | 🔴 (기준은 프리미엄 기능, 행 안 보임) | |
| | `PrivacyMessages` "Messages" | | 🟡 모두/내 연락처(`user.stranger_block`), "프리미엄 사용자도"·유료 💰 없음 | 6장 |
| | `PrivacyBirthday` "Date of Birth" | | ✅ (기본 내 연락처) + 예외 | `account.rs` |
| | `PrivacyGifts` "Gifts" | | 💰 | |
| | `PrivacyBio` "Bio" | | ✅ + 예외 | `account.rs` |
| | `PrivacyMusic` "Saved Music" | | 🔴 (저장 음악 없음) | |
| | `PrivacyInvites` "Invites" (그룹·채널 초대) | | ✅ 모두/연락처/아무도 + Always/Never Allow 예외 + `PrivacyInvitesInfo` | `user.group_add` + `requests.rs` |
| 새 대화 | `NewChatsFromNonContacts` "New chats from unknown users" / `ArchiveAndMute` "Archive and Mute" | | 🟡 머리·스위치·설명 ✅, 보관만(알림 끄기 없음) | `user.archive_non_contacts` |
| 고급 | `DeleteMyAccount` "Delete my account" / `DeleteAccountIfAwayFor3` "If away for" (1·3·6·12개월) | | 🟡 바로 삭제 ✅, 기간 자동 삭제 🔴 | `AccountPage` |
| 봇·웹 | `PrivacyBots` "Bots and websites": `TelegramPassport`, `PrivacyPaymentsClear`, `PrivacyBiometryBotsButton`, `WebSessionsTitle` "Logged in with Telegram" | | ⛔/💰 | |
| 연락처 | `SyncContactsDelete`, `SyncContacts` "Sync Contacts", `SuggestContacts` "Suggest Frequent Contacts" | | ⛔ 전화번호부 안 올림 | |
| 비밀 대화 | `SecretChat` "Secret chats": `MapPreviewProvider` "Map Preview Provider", `SecretWebPage` "Link Previews" | | 🟡 링크 미리보기 ✅(설명은 우리 것: 보내는 기기가 만듦), 지도 제공자 🔴(지도 중계 `server.map_relay` 있음) | `PrivacySettingsBody`, `user.link_preview` |
| (우리만) | 읽음 표시, 입력 중 표시, 아이디로 찾기, 메시지 요청함, 낯선 상대 표시, 모르는 그룹 안내, 아이디 링크·QR, 고스트 모드, 화면 캡처·키보드·PC 화면 보호, 키 새로 고침 | | ✅ 기준 행 아래 "Secretgram" 묶음 | `Settings.kt` `PAGES["privacy"]`, `SecurityBlock` |
| | `Passcode` 행 값(켬/끔) | | ✅ → 기존 보안 화면 | `PrivacySettingsBody` |

---

## 6. 공개 범위 한 화면 `PrivacyControlActivity` (모든 종류)

공통 행: `sectionRow` 제목 → `LastSeenEverybody` "Everybody" / `LastSeenContacts` "My Contacts" / `LastSeenNobody` "Nobody"
→ 설명 → 예외 `AlwaysShareWith` "Always Share With" / `NeverShareWith` "Never Share With" (또는 `AlwaysAllow`/`NeverAllow`) → `CustomShareSettingsHelp`.
위에 미리보기 말풍선(예: 전달 미리보기)이 있는 종류도 있다.

| 종류 (`PRIVACY_RULES_TYPE_*`) | 제목 키 = English | 추가 행 | 우리 상태 |
|---|---|---|---|
| LASTSEEN (0) | `LastSeenTitle` "Who can see your Last Seen time?" | `HideReadTime` "Hide Read Time" + `HideReadTimeInfo`; `PrivacyLastSeenPremium` "Subscribe to … Premium"; `CustomHelp` | ✅ 3단계 + 예외(보내기: 모든 멤버가 허락될 때만 `seen`; 보기: 대칭), Hide Read Time ✅(1:1만, `account.rs` `read_time_hidden`). 프리미엄 행 🔴, 대략 시간("최근") 🔴 |
| INVITE (1) | `WhoCanAddMe` "Who can add me to group chats?" | `WhoCanAddMeInfo`, `CustomShareInfo` | ✅ 3단계 + Always/Never Allow(`requests.rs`) |
| CALLS (2) | `WhoCanCallMe` "Who can call me?" | P2P 하위 화면(3) | ✅ `WhoCanCallMeInfo`, 예외 `AlwaysAllow`/`NeverAllow` + `CustomCallInfo`, `PrivacyP2PHeader` → `PrivacyP2P2` 줄 (PrivacyControlActivity.java:1582) |
| P2P (3) | `P2PEnabledWith` "Use peer-to-peer with" (`P2PEverybody`/`P2PContacts`/`P2PNobody`) | `PrivacyCallsP2PHelp`, `CustomP2PInfo` | ✅ (기본값 내 연락처 — 기준 소스에 없음, 서버 기본값) |
| PHOTO (4) | `PrivacyProfilePhotoTitle` "Who can see my profile photo?" | `SetPhotoForRest` "Set Public Photo" / `UpdatePhotoForRest` / `RemovePublicPhoto` + `PhotoForRestDescription` | 🟡 범위 3단계 + 예외 ✅(`profile.rs` `photo_allowed`), 공개용 다른 사진 🔴 |
| FORWARDS (5) | `PrivacyForwardsTitle` "Who can add a link to my account when forwarding my messages?" | 미리보기 말풍선, `PrivacyForwardsInfo` | 🟡 화면·미리보기 ✅, "아무도" 고정(다른 칸 흐림) |
| PHONE (6) / ADDED_BY_PHONE (7) | `PrivacyPhoneTitle`, `PrivacyPhoneTitle2` "Who can find me by my number?" | | ⛔ |
| VOICE_MESSAGES (8) | `PrivacyVoiceMessagesTitle` "Who can send me voice messages?" | 프리미엄 | 🔴 |
| BIO (9) | `PrivacyBioTitle` "Who can see my bio?" | | ✅ + 예외 |
| MESSAGES (10) | `PrivacyMessagesTitle` "Who can send me messages?" | `PrivacyMessagesContactsAndPremium` "My Contacts and Premium users", `PrivateMessagesChargePrice` "Charge for Messages", 가격 슬라이더 `PrivateMessagesPriceHeader` | 🟡 모두/내 연락처(아무도 행 없음, 기준과 같음), 프리미엄 사용자 예외 🔴, 유료 💰 |
| BIRTHDAY (11) | `PrivacyBirthdayTitle` "Who can see my birthday?" | `PrivacyBirthdaySet` "Add my birthday >" | ✅ + 예외 + 생일 추가 줄 |
| GIFTS (12) | `PrivacyGiftsTitle` "Automatically display gifts from" | `PrivacyGiftsShowIcon`, 종류 `PrivacyGiftsTypeUnlimited/Limited/Unique/FromChannels/Premium` | 💰 |
| MUSIC (14) | `PrivacyMusicTitle` "Who can see my saved music in profile?" | | 🔴 |
| 예외 사람 고르기 `GroupCreateActivity` (모드: `AlwaysShareWithTitle`/`NeverShareWithTitle`) + `PrivacyUsersActivity` (목록·삭제) | | | 🟡 연락처 고르기 창(검색·체크·완료·`Delete All Exceptions`) ✅, 그룹 통째로 예외 🔴. Save 버튼·나갈 때 "Apply Changes?"(1757-1771) ✅. 예외는 기기에 저장(`privacy/<종류>`, 내 기기끼리 동기화) | `AccountScreens.kt` `PrivacyControlScreen`, `UsersPicker` |

---

## 7. 암호 잠금 `PasscodeActivity`

| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 만들기: `CreatePasscode`, `CreatePasscodeInfoPIN` "Please enter any 4 digits…", `ConfirmCreatePasscode`, PIN/비밀번호 전환 `PasscodeSwitchToPassword`/`PasscodeSwitchToPIN`, `PasscodeReinstallNotice` | 🟡 PIN·생체·잠금 문장 ✅, 화면 모양 다름(입력란 + 버튼) | android `DeviceScreens.kt` `AppLockSettings`, `UnlockOptions` |
| `ChangePasscode` "Change Passcode" | 🟡 끄고 다시 켜기 | |
| `UnlockFingerprint` "Unlock with Fingerprint" | ✅ | `bio_enable` |
| `AutoLock` "Auto-lock" (끔/1분/5분/1시간/5시간, 기본 1시간 SharedConfig.java:236) + `AutoLockInfo` | ✅ 기기에 저장, PC 창 포커스·안드로이드 onStop 기준 (안드로이드는 컴파일 못 해 봄 🟡) | `Sessions.kt` `AutoLock`, `SessionsSettings.kt` `AutoLockCard`, desktop `Main.kt` |
| `ScreenCaptureHeader` "App Content in Task Switcher" / `ScreenCaptureShowContent` "Show Content" + `ScreenCaptureInfo` | ✅ | `user.app_switcher_blur` |
| `DisablePasscode` "Turn Passcode Off" (빨강) | ✅ | `pin_disable` |
| `PasscodeScreenHint` "Tap a lock icon on the chats page…" (대화 목록 머리에 자물쇠 아이콘) | 🔴 | |
| `ForgotPasscode` "Forgot passcode?" | 🔴 | |

## 8. 2단계 인증 `TwoStepVerificationActivity` / 패스키 `PasskeysActivity`
| 항목 | 우리 상태 |
|---|---|
| 소개 `SetAdditionalPasswordInfo` + `TwoStepVerificationSetPassword` → `CreatePassword` → `ReEnterPassword` (`PasswordDoNotMatch`) → `PasswordHint` (`PasswordAsHintError`, Skip) → `RecoveryEmailTitle` → (우리) 복구 문구 → `TwoStepVerificationPasswordSet` / `TwoStepVerificationPasswordReturnSettings` | ✅ 순서 그대로. "SMS 코드" 자리는 복구 문구: 비밀번호는 문구에 더해져(Argon2id 64MiB·3회 + HKDF), 비밀번호 없이는 문구만으로 계정을 못 되찾음. 힌트는 문구에서 만든 키로 AES-256-GCM 봉인해 서버에 둠(서버는 못 읽음). 복구 이메일 ⛔ — 서버가 계정과 연결된 주소를 알게 돼서 받지 않고 화면에서 그 이유를 말하고 건너뛰기만 | `TwoStepUi.kt`, `tree-core/src/recovery.rs`, `tree-client/src/recovery_password.rs`, 서버 `recovery_password.rs` |
| 켠 뒤: `PleaseEnterCurrentPassword` → `ChangePassword`, `TurnPasswordOff` (`TurnPasswordOffQuestionTitle`/`TurnPasswordOffQuestion`/`Disable`), `SetRecoveryEmail`, `EnabledPasswordText` | ✅ (비밀번호 확인은 기기 안 검증값, 바꾸기·끄기는 현재 비밀번호+문구로 서버가 바로 적용). 이메일 행은 ⛔ 설명 |
| 새 기기 로그인: `YourPassword`, `LoginPasswordText`, 힌트, `ForgotPassword` | ✅ 시작 화면 "복구 문구로 계정 되찾기" → 비밀번호 필요하면 힌트와 함께 묻기. 잊었으면: 로그인된 기기에서 새 문구(7일 뒤 적용 — 기준의 7일 재설정과 같은 대기) |
| `YourPasswordHeader` 카드 (`YourPasswordRememberNo`/`Yes`) | ✅ 30일마다(주기는 기준 소스에 없음) |
| `PasskeyAdd` "Add Passkey", `PasskeyTopInfo`, 행(`PasskeyCreatedOn`/`PasskeyLastUsedOn`), 삭제(`PasskeyDeleteTitle`/`PasskeyDeleteText`), `PasskeyNoOptionsTitle`, 패스키로 로그인 `StartTextPasskey` | ✅ 서버 WebAuthn(ES256·EdDSA, 챌린지 1회·5분, RP 해시, 사용자 확인 비트, 카운터, `PASSKEY_RP_ID` 없으면 꺼짐) + 엔진 테스트 통과. 안드로이드 Credential Manager(`AndroidPasskeys.kt`)는 SDK가 없어 미컴파일·미검증. PC: 시스템 패스키 API 없음 → 기준처럼 행 숨김. `PasskeyFeature*` 소개 시트·`PasskeyPopup` 카드 🟡(행에서 바로 추가) |

## 9. 메시지 자동 삭제 기본값 `AutoDeleteMessagesActivity`
| 항목 | 우리 상태 |
|---|---|
| `MessageLifetime` 머리, `ShortMessageLifetimeForever` "Off", `AutoDeleteAfter1Day` "After 1 day", `AutoDeleteAfter1Week`, `AutoDeleteAfter1Month`, `SetCustomTime` "Set Custom Time" | ✅ 1일·1주·31일(AutoDeleteMessagesActivity 42-44), 직접 고르기(값 17개, AlertsCreator 5933-5951), 켤 때 확인, `GlobalAutoDeleteInfo` 링크 → 지금 대화 고르기(`SelectChats`) 적용. 내가 시작하는 새 대화에 `chat.disappearing`(`account.rs` `apply_default_ttl`, `AppModel.newChat/chatWith`). 머리 그림은 Material 아이콘(기준 스티커 안 씀) | `AccountScreens.kt` `AutoDeleteScreen`, `TtlChatsScreen` |
| 대화 안 팝업 `AutoDeletePopupWrapper`: `AutoDelete1Day` "1 day", `AutoDelete7Days` "1 week", `AutoDelete1Month` "1 month", `AutoDeleteDisable` "Disable", `AutoDeletePopupDescription` | ✅ 대화 정보의 "메시지 자동 삭제" 행 → 메뉴(1일·1주·1개월·직접·끄기 + 설명 + 기본값 링크), 관리자만 | `AccountScreens.kt` `ChatAutoDeleteRow` |

---

## 10. 기기(세션) `SessionsActivity` + `SessionBottomSheet`

| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 위 그림 + `AuthAnotherClient` "Scan QR Code" (msg_qrcode) | ✅ "기기 연결 (QR 찍기)" | `DevicesPage` |
| `CurrentSession` "Current session" (기기 이름·앱·위치·시각) | ✅ 이름·앱·버전·OS (위치·IP는 서버가 안 모아서 ⛔) | `SessionsSettings.kt` `SessionCell`, 엔진 `sessions.rs` (기기 설명은 내 기기끼리 self 그룹으로 암호화 동기화) |
| `TerminateAllSessions` "Terminate All Other Sessions" (빨강) + `ClearOtherSessionsHelp` | ✅ 확인 대화상자·`AllSessionsTerminated` | `terminate_other_devices` |
| `OtherSessions` "Active sessions" 목록(기기 아이콘·이름·앱 버전·IP 위치·마지막 활동) | ✅ 둥근 그라데이션 아이콘(SessionCell 색), 이름·앱·마지막 활동(시간 단위) / IP 위치 ⛔ | `SessionsSettings.kt` |
| `LoginAttempts` "Incomplete login attempts" + `LoginAttemptsInfo` | 🔴 | |
| `TerminateOldSessionHeader` "Automatically terminate old sessions" / `IfInactiveFor` | ✅ 1주/3개월/6개월/1년, 쓰는 기기가 하루 한 번 오래된 기기를 내보냄(기준은 서버가 함). 기본값은 기준 소스에 없음 → 6개월 | `sessions.rs` `terminate_inactive_devices` |
| 세션 상세 시트: `Application`, `Location`, `IpAddress`, `AcceptSecretChats`, `AcceptCalls`, `TerminateSession` | 🟡 70dp 아이콘·이름 20·시각 13·`Application`·`TerminateSession`(+확인) ✅, 위치·IP ⛔(안 모음), 비밀 대화·통화 받기 🔴(기능 없음) | `SessionSheet` |
| 웹 로그인 `OtherWebSessions`, `TerminateAllWebSessions` | ⛔ | |
| (우리만) 6자리 확인 숫자 안내 | ✅ | `DevicesPage` Caption |

---

## 11. 알림과 소리 `NotificationsSettingsActivity`

| 구역 | 항목 (키 = English) | 우리 상태 |
|---|---|---|
| 계정 | `AllAccounts` "All Accounts" / `ShowNotificationsForInfo` | ✅ 계정 2개 이상일 때만(`NotificationsSettingsActivity.java:170-178`), 끄면 지금 계정만 알림. 알림에 계정 이름(`NotificationsController.java:4341`, 안드로이드 subText) |
| `NotificationsForChats` | `NotificationsPrivateChats` "Private Chats" (msg_openprofile) → 12장 | ✅ 64dp 행·회색 아이콘·켬/끔/예외 수·스위치(예외 있으면 `NotificationsExceptionsAlert`), PC 알림에 적용 |
| | `NotificationsGroups` "Groups" (msg_groups) | ✅ |
| | `NotificationsChannels` "Channels" (msg_channel) | ✅ |
| | `NotificationStories` "Stories" (msg_menu_stories) | 🟡 설정만 저장 (스토리는 있음, 45장 — 이 행이 알림을 막지는 않음) |
| | `NotificationReactions` "Reactions" (`NotificationReactionsMessages`/`…Stories`) | 🟡 설정만 저장 (반응 알림 이벤트 없음) |
| 통화 `VoipNotificationSettings` | `Vibrate`, `VoipSettingsRingtone` "Ringtone" | 🟡 저장만 (통화 기능 없음) |
| 배지 `BadgeNumber` "Badge Counter" | `BadgeNumberShow` "Enabled", `BadgeNumberMutedChats` "Include Muted Chats", `BadgeNumberUnread` "Count Unread Messages" | ✅ 규칙 `Notify.badge`(NotificationsController.java:1787), PC 작업 표시줄 배지(지원하는 OS만: macOS), 안드로이드 런처 배지 🔴. 앱 안 탭 배지는 그대로 |
| 앱 안 `InAppNotifications` | `InAppSounds`, `InAppVibrate`, `InAppPreview`, `InChatSound` "In-Chat Sounds", `InAppPopup` (구판 Android) | ✅ 소리·미리보기·대화방 안 소리는 PC에서 동작(시스템 삐 소리), 진동·팝업은 저장만 🟡 |
| 이벤트 `Events` | `ContactJoined` "Contact joined …", `PinnedMessages` "Pinned Messages" | 🟡 고정 메시지 알림 ✅(`TreeEvent.Pinned`), 연락처 가입은 저장만(가입 알림 이벤트 없음) |
| 기타 `NotificationsOther` | `NotificationsService` "Keep-Alive Service", `NotificationsServiceConnection` "Background Connection", `RepeatNotifications` | 🟡 화면·저장 ✅(기본 끔/끔/60분), 실제 동작은 UnifiedPush(`Push.kt`) — 안드로이드 연결 🔴 |
| 초기화 `Reset` | `ResetAllNotifications` "Reset All Notifications" / `UndoAllCustom` | ✅ 확인 → 기기 설정 기본값 + 모든 음소거 해제 |
| (우리) | 알림에 내용 보이기 `user.notification_content` | ✅ (≈ 12장 `MessagePreview`) |

## 12. 종류별 알림 `NotificationsCustomSettingsActivity`
| 항목 | 우리 상태 |
|---|---|
| 켬 스위치, `MessagePreview` "Message Preview", `NotificationShowSenderNames` "Show Senders Name" | ✅ 종류별, PC 알림에 적용 (`NotificationSettings.kt` `NotifyTypePage`) |
| `Sound`, `Vibrate`, `NotificationsImportance` "Importance"(High/Urgent/Low/Medium), `PopupNotification` | 🟡 더 보기/간단히·LED 색·진동·팝업·중요도 화면 ✅, 소리는 기본값/소리 없음(PC 삐 소리) ✅, 진동·중요도·LED·팝업은 안드로이드 몫이라 저장만 |
| 스토리: `NotifyMeAboutNewStories`, `NotifyMeAboutImportantStories` | 🟡 저장만 |
| 반응: `NotifyAboutReactionsFromEveryone`/`…Contacts` | 🟡 저장만 |
| 예외 `NotificationsAddAnException` "Add an Exception", `NotificationsDeleteAllException`, 빈 화면 `NoExceptions` | ✅ 대화 고르기 → 새 예외 화면, 예외 행(사진·Custom/Muted/In 5 hours), 모두 삭제(+확인) |

## 13. 대화 하나의 알림 `ProfileNotificationsActivity` + 대화 안 알림 팝업 `ChatNotificationsPopupWrapper`
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 팝업: `SoundOff` "Disable sound"/`SoundOn`, `MuteFor1h` "Mute for 1 hour", `MuteForPopup` "Mute for..."(날짜 고르기), `NotificationsCustomize` "Customize", `MuteNotifications` "Mute forever", `UnmuteNotifications` "Unmute" | 🟡 1시간/8시간/1주/계속 대화상자, 소리만 끄기·직접 기간 🔴 | `ChatExtras.kt` `MuteDialog`, `muteLabel` |
| 화면: `Notifications`, `MessagePreview`, `Sound`, `Vibrate`, `NotificationsImportance`, `SmartNotifications`, `ProfilePopupNotification`, `NotificationsLed`, `VoipSettingsRingtone`, `StoriesSoundEnabled`, `ResetCustomNotifications` | 🟡 순서대로 ✅ (미리보기·소리는 PC에 적용, 나머지 저장만, 똑똑한 알림 규칙은 아직 안 씀, 스토리 행 없음) — 대화 정보 "알림" 행에서 | `ChatNotifyPage`, `ChatNotifyRow` |
| 소리 고르기 `NotificationsSoundActivity` (기본·시스템·올린 소리, 5초 이하 `ringtoneDurationMax`=5) | 🟡 시스템 소리 "소리 없음"/"기본값"만, 시스템 목록·올린 소리 🔴 | `SoundDialog` |

---

## 14. 데이터와 저장공간 `DataSettingsActivity`

| 구역 | 항목 (키 = English) | 타일 | 우리 상태 | 우리 위치 |
|---|---|---|---|---|
| 사용량 `DataUsage` "Disk and network usage" | `StorageUsage` "Storage Usage" → 15장 | 4F85F6→3568E8 | ✅ 크기 표시 | `DataStorageSettings.kt` `DataPage` |
| | `NetworkUsage` "Data Usage" → 16장 | 55CA47→27B434 | 🟡 행 ✅, 화면은 "아직 안 셈" | `DataUsagePage` |
| | `StoragePath` "Storage Path" (SD카드 있을 때) | F09F1B→E18A11 | 🔴 | |
| `AutomaticMediaDownload` | `WhenUsingMobileData`, `WhenConnectedOnWiFi`, `WhenRoaming` → 17장, `ResetAutomaticMediaDownload` | | ✅ 망별 프리셋(모바일=보통, 와이파이=높음, 로밍=낮음) + 요약 "Photos, Videos (10 MB)…" + 초기화(기본과 다를 때만). 엔진 `user.auto_download` 옵션을 프리셋에 맞춤, 로밍은 플랫폼이 알려 줘야(안드로이드 🔴) | `DataSettings.kt`, `DataPage` |
| `SaveToGallerySettings` "Save to Gallery" | `SaveToGalleryPrivate`, `SaveToGalleryGroups`, `SaveToGalleryChannels` → 18장 | | 🟡 화면·저장 ✅, 실제 갤러리 저장은 안드로이드 몫 🔴 | `SaveGalleryPage` |
| `Streaming` | `EnableStreaming` "Stream Videos and Audio Files" | | 🟡 저장만 (스트리밍 재생 없음) | |
| `Calls` | `VoipUseLessData` "Use less data for calls" | | 🟡 저장만 (통화 없음) | |
| `Proxy` | `ProxySettings` "Proxy Settings" → 19장 | | 🔴 행만(준비 중) | |
| | `PrivacyDeleteCloudDrafts` "Delete All Cloud Drafts" | | ⛔ 초안은 기기에만 | |
| (우리) | 저장 공간 자동 정리, 지금 정리하기 | | ✅ 저장 공간 사용량 화면 맨 아래로 옮김 | `user.storage_clean` |

## 15. 저장공간 사용량 `CacheControlActivity` (+ `KeepMediaPopupView`, `CacheChatsExceptionsFragment`)
| 항목 | 우리 상태 |
|---|---|
| 원형 그래프 + `StorageUsageTelegram` "… uses %s of your device storage." | ✅ 고른 종류만 그래프(statisticChartLine 색, 낮/밤) |
| 종류별 체크: `LocalPhotoCache`, `LocalVideoCache`, `LocalDocumentCache`, `LocalMusicCache`, `LocalAudioCache` "Voice messages", `LocalStoriesCache`, `LocalStickersCache` "Stickers & Emoji", `LocalProfilePhotosCache`, `LocalMiscellaneousCache`, `LocalLogsCache`, `LocalOther` → `ClearCache` "Clear Cache" | 🟡 사진·동영상·문서·음악·음성 + 비율·크기 + 캐시 지우기(+`CacheWasCleared`) ✅ (엔진 `storage_usage.rs`), 스토리·스티커·프로필 사진·기타·로그 🔴(따로 캐시 안 함) |
| `AutoDeleteCachedMedia` "Auto-remove cached media": `PrivateChats`/`GroupChats`/`CacheChannels`/`CacheStories` 각각 기간(`KeepMediaForever`…) + 예외 `AddAnException` | ✅ 4행(기본 계속/1개월/1주/2일), 1일·2일·1주·1개월·안 함, 동기화할 때 시간마다 적용 / 대화별 예외 🔴 (기준: "열어 보지 않은" 기간, 우리: 받은 뒤 기간) | 
| `MaxCacheSize` "Maximum cache size" 슬라이더 + `MaxCacheSizeInfo` | ✅ 기기 크기에 따른 2/5/16/32 GB·제한 없음, 넘으면 오래된 것부터 |
| `ClearLocalDatabase` "Clear Local Database" | ⛔ 기록이 기기에만 있어서 지우면 되돌릴 수 없음 (기준도 지금은 숨김: CacheControlActivity.java:2645 주석) |

## 16. 데이터 사용량 `DataUsage2Activity`
| 항목 | 우리 상태 |
|---|---|
| 탭 `NetworkUsageAllTab` All / `NetworkUsageMobileTab` Mobile / `NetworkUsageWiFiTab` Wi-Fi / `NetworkUsageRoamingTab` Roaming, 원형 그래프, 종류별(사진·영상·파일·음악·음성·메시지·통화) `BytesSent`/`BytesReceived`, `ResetStatistics` | 🔴 엔진이 망별 바이트를 안 셈 (빈 화면만) |

## 17. 자동 다운로드 한 종류 `DataAutoDownloadActivity`
| 항목 | 우리 상태 |
|---|---|
| `AutoDownloadMedia` 켬, 프리셋 `AutoDownloadDataUsage` (낮음/보통/높음), `AutoDownloadTypes` | ✅ 켬/끔 + 꺼졌을 때 안내, 낮음/보통/높음(+사용자 지정) 슬라이더 (`AutoDownloadPage`) |
| `AutoDownloadPhotosTitle`/`…VideosTitle`/`…FilesTitle` → 각각 `AutodownloadContacts`, `AutodownloadPrivateChats`, `AutodownloadGroupChats`, `AutodownloadChannels` + 최대 크기 `AutoDownloadMaxVideoSize`/`AutoDownloadMaxFileSize` + `AutoDownloadPreloadVideo`, `AutoDownloadPreloadMusic` | ✅ 종류별 대화상자(4종 대화 체크·기준 크기 슬라이더 500KB~2000MB·미리 받기 저장), 요약 문구 그대로 / 엔진 안전 규칙상 모르는 사람 파일은 여전히 안 받음, 미리 받기는 저장만 🟡 |
| `AutoDownloadAudioInfo` "Voice messages are tiny, so they're always downloaded automatically." | ✅ 음성은 프리셋과 상관없이 받음 (`DataRules.wants`) |

## 18. 갤러리 저장 `SaveToGallerySettingsActivity`
| `SaveToGalleryPhotos` Photos, `SaveToGalleryVideos` Videos + 최대 크기, 예외 `AddException`/`EditException`/`DeleteException` | 🟡 사진·동영상·최대 크기(512KB~4000MB, 기준 70% 지점 100MB) 화면·저장 ✅, 갤러리 저장 동작·예외 🔴 |
|---|---|

## 19. 프록시 `ProxyListActivity` / `ProxySettingsActivity`
| `UseProxySettings` "Use Proxy", `UseProxyRotation` "Auto-switch proxies", `ProxyConnections` 목록(상태 `Connected`/`Checking`/`Available`/`Unavailable`, `Ping`), `AddProxy`, `DeleteAllProxies` | 🔴 (검열 우회용. 우리 서버 하나라 낮음 — 단 국가 차단 대비 필요성은 정원 결정) |
|---|---|

---

## 20. 대화 폴더 `FiltersSetupActivity` / `FilterCreateActivity` / `FilterChatlistActivity`

구현: `Folders.kt` (2026-11-29, 웨이브 B7). 엔진 `crates/tree-client/src/organize.rs` (손으로 넣은 대화 읽기 `folder_hand_chats` 추가).

| 항목 (키 = English) | 메모 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 위 그림 + `CreateNewFilterInfo` | Lottie `filters` | ✅ 문구 + 폴더 아이콘(기준 Lottie 그림은 안 가져옴) | `FiltersSetupPage` |
| 머리 `Filters` "Folders": 폴더 행(이름 + 포함 요약 `FilterAllChats`/`FilterContacts`/…/`Exception`, 끌어서 순서 `FilterReorder`, 공유 아이콘 `FilterShare`, 더보기 `FilterEditItem` Edit / `FilterDeleteItem` Delete) | 첫 행 "All Chats"는 프리미엄이면 이동 가능 | ✅ 이름·요약(`FiltersSetupActivity.java:491-549`)·⋮ 편집/삭제(+확인 창)·순서(위로/아래로). 🟡 끌어서 순서 대신 메뉴, 공유 아이콘 🔴(초대 링크 없음) | `FiltersSetupPage` |
| `CreateNewFilter` "Create New Folder" | 한도 10 | ✅ → 새 폴더 편집 화면 | `FolderEditScreen("")` |
| 추천 `FilterRecommended` | 기준은 서버가 줌 | 🟡 서버 추천 없음 → 기준 문구에 있는 두 개(`FilterNameUnread` 안 읽음, `FilterNameNonMuted` 알림 켠 대화) + "추가" | `FiltersSetupPage` |
| `FolderShowTags` "Show Folder Tags" + `FolderShowTagsInfo(Premium)` | 대화 행에 폴더 색 태그 | ✅ 프리미엄일 때(기준과 같음), 태그 14.66dp·10sp 대문자·밤 20%/낮 10% (`DialogCellTags`) | `ChatList.kt` `FolderTags` |
| 폴더 만들기: 이름 입력(이모지 이름, `FilterNameAnimationsDisable`) | | ✅ 이름(12자) / 이모지 움직임 끄기 🔴 | `FolderEditScreen` |
| `FilterInclude`: `FilterAddChats` "Add Chats" + 종류 `FilterContacts` / `FilterNonContacts` / `FilterGroups` / `FilterChannels` / `FilterBots` | | ✅ 고르기 화면("대화 종류" + "대화" 체크), 고른 종류·대화는 목록에서 ✕로 빼기, 설명 `FilterIncludeInfo` | `ChatPicker` |
| `FilterExclude`: `FilterRemoveChats` + `FilterMuted` / `FilterRead` / `FilterArchived` | | ✅ 같은 방식, 설명 `FilterExcludeInfo` | `ChatPicker` |
| `FolderTagColor` "Folder color in chat list" (색 7개 + `FolderTagNoColor`) | 프리미엄 | ✅ 머리에 태그 미리보기 + 이름 색 7개 + 태그 없음, 새 폴더는 아무 색(`FilterCreateActivity.java:204`). 색은 이 기기에만 저장(`Look.folderColors`) | `FolderEditScreen` |
| `FilterShareFolder` → `FilterShareFolderButton` "Create an Invite Link", 링크 목록(`CopyLink`, `GetQRCode`, `DeleteLink`), 공유할 대화 고르기 `FilterChatlistActivity` (`FilterInviteHint`, `EditName`, `RevokeLink`) | 한도 `chatlistInvitesLimitDefault`=3 | 🔴 폴더 초대 링크는 서버에 "대화 묶음 초대" 저장소와, 받는 쪽이 각 대화(MLS 그룹)에 들어가는 절차가 새로 필요 — 큰 설계라 이번엔 못 함 | |
| `FilterDelete` "Delete Folder" (빨강) | | ✅ + 확인 창 `FilterDeleteAlert` | |
| 한도: 폴더 `dialogFiltersLimitDefault`=10(프리미엄 20), 폴더 안 대화 100(200), 폴더 안 고정 5(10) | `LimitReachedFolders`, `LimitReachedChatInFolders` | 🟡 폴더 10개 한도(넘으면 만들기 대신 안내), 프리미엄 20·대화 수 한도 🔴 | |
| 대화 → 폴더 넣기 | | ✅ | `FolderPickDialog` |

---

## 21. 절전 `LiteModeSettingsActivity`

| 항목 (키 = English) | 아이콘 | 우리 상태 |
|---|---|---|
| `LiteBatteryTitle` "Low power mode" 슬라이더: `LiteBatteryAlwaysDisabled` / `LiteBatteryWhenBelow` "When below %s" / `LiteBatteryAlwaysEnabled` + `LiteBatteryInfo*` | | ✅ 기본 10%, 켜지면 모든 항목 끔·바꾸기 막음(`LiteBatteryRestricted`), PC는 리눅스 노트북 배터리 읽음, 안드로이드 BatteryManager |
| `LiteOptionsTitle` "Power saving options": `LiteOptionsStickers` "Animated Stickers" (하위: `LiteOptionsAutoplayKeyboard`, `LiteOptionsAutoplayChat`) | msg2_sticker | 🟡 화면·n/m·펼치기 ✅, 저장만 (움직이는 스티커 없음) |
| `LiteOptionsEmoji` "Animated Emoji" (하위: 키보드·반응 메뉴·대화) | msg2_smile_status | 🟡 저장만 |
| `LiteOptionsChat` "Animations in Chats" (하위 배경 회전·주제 옆 메뉴·스포일러·흐림·확대·먼지 삭제) | msg2_ask_question | 🟡 "배경 회전" ✅ 대화 배경 그라데이션 움직임에 적용(`Wallpapers.kt` `WallpaperBox`), 나머지 저장만 (해당 효과 없음) |
| `LiteOptionsCalls` "Animations in Calls" | | 🟡 저장만 |
| `LiteOptionsAutoplayVideo` "Autoplay Videos", `LiteOptionsAutoplayGifs` "Autoplay GIFs" | | 🟡 저장만 (자동 재생 없음) |
| `LiteOptionsParticles` "Particles", `LiteSmoothTransitions` "Enable Smooth Transitions" | | 🟡 저장만 (화면 전환 애니메이션 없음) |
| (우리) "애니메이션 줄이기"(입력 중 점·배경) | | ✅ 절전 화면 맨 아래 "Secretgram" 묶음 (`PowerSettings.kt`) |

## 22. 언어 `LanguageSelectActivity`
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 언어 목록(이름 + 자국어 이름, 검색, `LanguageCustom` "Custom") | 🟡 한국어·영어 2개 | `LanguagePage` |
| `TranslateMessages` 머리: `ShowTranslateButton` "Show Translate Button", `ShowTranslateChatButton` "Translate Entire Chat", 번역 안 할 언어 `RestrictedLanguagesSelectActivity` | 🔴 (기기 안 번역만 가능 — PARITY.md W6) | |

---

## 23. 스티커와 이모지 `StickersActivity` (+ `ArchivedStickersActivity`, `FeaturedStickersActivity`, `ReactionsDoubleTapManageActivity`)

| 항목 (키 = English) | 아이콘 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| `FeaturedStickers` "Trending Stickers" (수) | msg2_trending | 🔴 서버에 추천 팩 목록이 없음(우리 팩은 링크로만 퍼짐) | |
| `ArchivedStickers` "Archived Stickers" (수) | msg2_archived_stickers | ✅ 보관한 팩이 있을 때만(기준 그대로), 보관 화면 "Add"·빈 화면·`ArchivedStickersInfo` | `StickersScreen.kt` (`archived`), 엔진 `sticker_lists.rs` `archive_sticker_pack` |
| `Emoji` "Emoji" (이모지 팩 수) → 이모지 팩 화면(`SuggestAnimatedEmoji` "Suggest Animated Emoji", `ChooseStickerMyEmojiPacks`, `FeaturedEmojiPacks`, `ShowMoreEmojiPacks`, `ArchivedEmojiPacks`) | msg2_smile_status | 🟡 행·수·"My emoji packs" 목록(보관·링크 복사·순서·삭제)·보관한 이모지 팩·`EmojiBotInfo` ✅ / `SuggestAnimatedEmoji`·추천 팩 🔴 (커스텀 이모지를 글에 넣는 기능이 엔진에 없음 — 반응에만 씀) | `StickersScreen.kt` (`emoji`) |
| `DoubleTapSetting` "Quick Reactions" → 빠른 반응 고르기 (`DoubleTapPreviewRational`) | msg2_reactions2 | 🔴 (두 번 누르면 답장) | `MessageBubble` `onDoubleClick = onReply` |
| `StickersBotInfo` "Artists are welcome to add their own sticker sets using our @stickers bot." | | ✅ BotFather(/newpack)로 | `StickersScreen.kt`, 팩이 없을 때 스티커 탭 안내 |
| 머리 `StickersSettings` "Settings": `SuggestStickers` "Suggest stickers by emoji" (All/Installed/None) | | 🟡 고르기 ✅, 글이 이모지 하나면 입력창 위에 그 이모지 스티커 줄 ✅ / "All Sets"는 기준 앱 서버 팩 검색이라 이 기기 팩만(= My Sets) | `StickersScreen.kt`, `PanelInput.kt` `StickerSuggestions`, `Look.suggestStickers` |
| `LargeEmoji` "Large Emoji" | | ✅ | `StickersScreen.kt`, `LookPage` "이모지 크게 보기" (같은 `Look.bigEmoji`) |
| `DynamicPackOrder` "Dynamic Pack Order" + `DynamicPackOrderInfo` | | ✅ 기본 켬(SharedConfig 기본값), 보낸 팩이 앞으로 | `Look.dynamicPackOrder`, `StickerLists.send`, 엔진 `move_sticker_pack_to_front` |
| `ChooseStickerMyStickerSets` "My sticker sets": 팩 행(미리보기·이름·개수, 끌어서 순서, 메뉴 `StickersHide` "Archive", `StickersReorder`, 공유, 링크 복사, 삭제) | | 🟡 행 58dp(StickerSetCell)·메뉴 Archive/Copy link/Reorder(끌기)/Remove ✅, 머리글은 기준처럼 추천 팩이 있을 때만이라 안 보임 / Share 🔴 (공유 시트 플랫폼 함수 없음) | `StickersScreen.kt` `ReorderablePacks`, 엔진 `reorder_sticker_packs` |
| 마스크 `ArchivedMasks`, `MasksInfo` | | 🔴 | |
| 한도 `ArchivedStickersInfo` "You can add up to 200 sticker sets." | | 🟡 문구 ✅ / 200개 넘을 때 자동 보관 🔴 | `StickersScreen.kt` |

---

## 24. 프리미엄 `PremiumPreviewFragment` (+ `PremiumFeatureBottomSheet`, `LimitReachedBottomSheet`, `DoubledLimitsBottomSheet`)

화면은 기준 그대로 만듦(2026-11-29, `apps/ui/.../PremiumScreen.kt`, 이름은 "Secretgram Premium"). 실제 결제(스토어/PG)는 ⛔ 정원 결정 필요 + 변호사 확인 필요 — 구독 버튼은 기존 경로(“결제는 아직 준비 중이에요”, 서버 `POST /v1/premium/purchase` = 501)만.

| 화면 부분 | 우리 | 상태 |
|---|---|---|
| 설정 행 (제목만, 별 타일 #B659FF→#617CFF, `SettingsActivity.java:815-817`) | `Settings.kt` | ✅ |
| 배경: 4색 움직이는 그라데이션 #55A5FF/#A767FF/#DB5C9D/#F38926 (밤 #03080F/#020207/#000/#000), 0/.5/.78/1, 기준 행렬 그대로, 1↔3 왕복 | `PremiumGradients.drifting`, `rememberPremiumDrift` | ✅ |
| 머리: 190 별(우리가 그린 별, 기준 3D 모델은 안 씀) + 별 가루(100개, 140 원, 4dp/660ms, 수명 2~3초), 제목 22, 부제 14(두 줄 균등), 스크롤 시 별 축소·흐려짐·제목이 바로 감 | `PremiumStar`, `StarParticles` | 🟡 (3D 회전·끌어 돌리기·가루 흐림/회전 없음) |
| 요금제 카드(연간/6개월/월간, r16, 라디오 28) | `TierCard` | 🟡 가격은 스토어 값이라 없음(⛔), 할인 배지 없음 |
| 기능 목록 26행, 기준 순서·문구, 타일 28 r10 목록 전체 그라데이션, 밤 테두리, 화살표, 구분선 62 | `FeatureCard` | ✅ (서버 `premium_promo_order` 정렬은 없음 — 기본 순서) |
| 상태 줄(서버 status_text 자리, 흰 75%) | 우리 문구 + 이용 기한 | 🟡 |
| 아래 버튼 64(유리 r28, 버튼 r8 그라데이션) "Subscribe" | `PremiumBottomButton` | 🟡 반짝임(shimmer)·흐림 없음 |
| 기능 시트: 넘기기, 위 그라데이션 #5B9DE7/#AB87DD/#E794BE r24, 닫기 52, 점 11·n×5, 제목 20·설명 15, 버튼 48 | `PremiumFeatureSheet` | 🟡 기준의 영상(서버)은 없어 휴대폰 틀 + 기호, 스토리·비즈니스 하위 목록 페이지 없음 |
| 한도 2배 페이지(11개 한도, 무료/프리미엄 막대) | `LimitsPage` | 🟡 수치는 기준 기본값, 우리 서버는 아직 이 한도를 안 씀 |
| 이름·프로필 색 `PeerColorActivity`: 프로필/이름 탭, 미리보기 말풍선(답장·링크 미리보기), 7색 격자(기준 공식), 답장 아이콘, 안내, "Apply Style"(잠금), 저장 안 함 대화상자 | `PeerColor.kt`, 대화 설정 → "내 색 바꾸기" | 🟡 프로필 색·8열 격자는 서버 값이라 준비 중, 선물 색 ⛔ |
| 프리미엄 별 #33A8E6(밤 #46AAF7), 내 프로필에서 눌러 이모지 상태 | `Premium.kt`, `People.kt` | ✅ |

기능 행별 (시트에 "준비 중" 표시 여부):

| 기능 (English) | 우리에서 같은 기능 | 상태 |
|---|---|---|
| Doubled limits | 한도 자체가 거의 없음 | 🟡 준비 중 |
| Upgraded Stories | 스토리(45장): Priority Order(프리미엄 먼저) ✅, Stealth Mode ✅, Higher quality ✅(원본), Permanent Views History ✅, Expiration Durations ✅, Save Stories to Gallery ✅, Longer Captions ✅(2048), Links and Formatting ✅ 엔진(편집기 서식 막대는 🟡) | ✅ |
| 4Gb Upload Size | 2 GiB (`config.rs` DEFAULT_MAX_ATTACHMENT) | 🟡 준비 중 |
| Faster Download Speed | 해당 없음 | 🔴 준비 중 |
| Voice-to-Text Conversion | | 🔴 준비 중 |
| No Ads | 광고 없음 | ✅ |
| Infinite Reactions | 아무 이모지 반응 | ✅ |
| Premium Stickers | | 🔴 준비 중 |
| Animated Emoji | | 🔴 준비 중 |
| Advanced Chat Management | 기본 폴더·보관함·메시지 요청함(무료) | ✅ |
| Profile Badge | 프리미엄 별 | ✅ |
| Paid Messages | | ⛔ 돈 — 준비 중 표시 |
| Animated Profile Pictures | | 🔴 준비 중 |
| Tags in Saved Messages | | 🔴 준비 중 |
| Premium App Icon | | 🔴 준비 중 |
| Emoji Status | 프로필에서 설정 | ✅ |
| Real-Time Translation | | 🔴 준비 중 |
| Wallpaper for Both Sides | `Wallpapers.kt`, `wallpaper.rs` | ✅ |
| Name and Profile Colors | 이름 색·답장 아이콘 ✅, 프로필 색 준비 중 | 🟡 |
| Last Seen Times | 고스트 모드 | ✅ |
| Secretgram Business | 봇 게이트웨이 일부 | 🔴 준비 중 |
| Message Effects | | 🔴 준비 중 |
| Checklists | 체크리스트(무료) | ✅ |
| Disable Sharing | `chat.screenshot_block`, `chat.forwarding` | ✅ |
| AI Tools | | 🔴 준비 중 |
| Rich Formatting | | 🔴 준비 중 |
| 한도 도달 시트 `LimitReached*` | | 🔴 |

---

## 25. 대화 목록 `DialogsActivity`

### 25.1 머리·버튼
| 항목 (키 = English) | 치수·메모 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 제목(앱 이름) / 보관함 안에서 `ArchivedChats` "Archived Chats" | | ✅ "Secretgram" 큰 제목 | `ChatList.kt` `ChatListScreen` `BigHeader` |
| 암호 잠금 자물쇠 아이콘 | 잠금 켜면 보임 | ✅ 앱 잠금 켜면 보이고 누르면 바로 잠금 (`DialogsActivity.java:3193`) | `ChatList.kt` 머리 |
| 다운로드 아이콘 `DownloadsTabs` | 받는 중일 때 | 🔴 받기 목록 화면 없음 | |
| 검색 | | ✅ | |
| 스토리 줄(`DialogStoriesCell`), 내 스토리 `AddStory`, 메뉴 `ArchivedStories`, `SavedStories`, `StoryCameraHint` | | ✅ (45장) `StoryCameraHint` 🟡 | `StoriesUi.kt` `StoriesRow` |
| "+"/더보기 메뉴: `SwitchThemeToDay`/`SwitchThemeToNight`, `NewGroup` "New Group", `SavedMessages` "Saved Messages", `WalletAttachMoney`, 봇 메뉴, `Settings`, 프록시 `MenuProxyTitle` | | 🟡 연필 단추 메뉴에 새 그룹·QR 친구·새 채널·링크 참여·나에게 메모 | `ChatListScreen` FAB 메뉴 |
| 새 메시지 둥근 단추(연필) `NewMessageTitle` → 연락처 고르기(새 그룹·새 채널·연락처) + 위에 카메라(스토리) 단추 | FAB 56dp | 🟡 연필 → 메뉴(연락처 고르기 화면 없음) | |
| 상단 알림 카드: `PasskeyPopupTitle`, `GraceTitle`, `BirthdaySetupTitle` "Add your birthday!" | | 🔴 | |
| (우리만) QR로 친구 추가 아이콘, 메시지 요청 카드, 정원사 행 | | ✅ | `RequestsBanner`, `GardenerRow` |

### 25.2 폴더 탭 `FilterTabsView`
| 항목 | 치수 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 탭(`FilterAllChats` "All Chats", 좁으면 `FilterAllChatsShort`) + 폴더 이름 + 안 읽음 수(둥근 11.5dp) + 밑줄 표시 | 높이 `FILTER_TABS_HEIGHT`=36dp | ✅ 36dp, 14sp Medium, 고른 탭 28dp 알약(`actionBarTabLine` 31/255, 반지름 14), 안 읽음 17.33dp·11sp (`FilterTabsView.java:177-179, 909-919, 1510`) | `FolderChips` |
| 탭 길게: `FilterEdit` "Edit folder"/`FilterEditAll` "Edit folders", `LinkActionShare` Share, `MarkAllAsRead` "Mark all as read", `FilterMuteAll`/`FilterUnmuteAll`, `FilterReorder` Reorder, `FilterDeleteItem` Delete | | ✅ 기준 순서(`DialogsActivity.java:3721-3751`), Reorder는 왼쪽/오른쪽 옮기기, Share 🔴(폴더 초대 링크 없음) | `ChatListActions.kt` `FolderTabMenu` |
| 탭 끌어서 순서 | | 🟡 메뉴로 왼쪽/오른쪽 | |
| 옆으로 밀어 폴더 넘기기 | | ✅ 밀기 동작이 "Change Folder"일 때(기준과 같음) | `ChatList.kt` `folderPaging` |

### 25.3 대화 행 `DialogCell`
| 항목 | 치수 | 우리 상태 |
|---|---|---|
| 두 줄 70dp(사진 52dp, x=11 y=9) / 세 줄 76dp(사진 56dp, y=11), 사이 구분선 | 이름 16~17sp 굵게, 글 15~16sp, 시간 12sp, 안 읽음 수 12sp | ✅ 두 줄·세 줄(대화 설정 "Chat list view") — `ChatRow` |
| 이름 옆 표시: 확인 배지, 프리미엄 별/이모지 상태, 음소거 아이콘, 비밀 대화 자물쇠, 봇·채널 아이콘 | | 🟡 음소거·"채널" 태그 |
| 보낸 사람 이름 "나:"/이름: (`dialogs_messageNamePaint` 14sp) | | ✅ |
| 글 미리보기 안 사진·영상 작은 그림(최대 3개, thumbSize) | | 🔴 |
| 입력 중/녹음 중/사진 보내는 중 표시 | | 🟡 입력 중만 |
| 임시 저장 "Draft:" 빨강 | | ✅ |
| 시간 + 보냄/읽음 체크 | | ✅ |
| 안 읽음 수(음소거면 회색), @멘션 표시, 반응 표시(하트), 고정 핀, 안 읽음 표시 점 | | 🟡 수·핀·점 ✅, 멘션·반응 표시 🔴 |
| 폴더 태그(색 이름표) | | ✅ "Show Folder Tags"(프리미엄) — `FolderTags` |
| 온라인 점(사진 오른쪽 아래) | | 🔴 목록에선 없음 |
| 스토리 고리(사진 둘레) | | ⛔ 스토리 없음 |

### 25.4 밀기 `SwipeGestureSettingsView` (기본: 왼쪽으로 밀면 보관, 폴더 안이면 폴더 바꾸기)
| `SwipeSettingsPin`, `SwipeSettingsRead`, `SwipeSettingsArchive`, `SwipeSettingsMute`, `SwipeSettingsDelete`, `SwipeSettingsFolders` | ✅ 6가지(B1), "Change Folder" = 목록 밀어 폴더 넘기기(B7). 기준의 기본값(폴더 있으면 Change Folder)은 🟡 우리 기본은 보관 |
|---|---|

### 25.5 길게 누르기 → 고르기 모드 액션바 + 미리보기 메뉴
| 항목 (키 = English) | 아이콘 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 고르기 모드(여러 개): 액션바 `PinMessage`/`UnpinMessage` Pin, `Mute`/`Unmute`, `Archive`, `Delete`; 더보기 `DialogPin`, `FilterAddTo` "Add to folder", `FilterRemoveFrom` "Remove from folder", `MarkAsRead`/`MarkAsUnread`, `ClearHistory` "Clear history", `BlockUser` "Block user" | msg_pin, msg_mute, msg_archive, msg_delete, msg_addfolder… | ✅ (B1) 고정·알림·보관·삭제 + 더보기 읽음/안 읽음·폴더에 넣기/빼기·기록 지우기. `BlockUser` 🔴 | `ChatListActions.kt` `ChatSelectionBar` |
| 한 대화 길게(미리보기 + 메뉴): `MarkAsRead`/`MarkAsUnread`, `DialogPin`/`DialogUnpin`, `Mute`/`Unmute`, `Delete` | | 🟡 길게 = 고르기 모드(위 액션바에 같은 항목) ✅, 대화 미리보기 창 🔴 | `ChatRow` |
| 삭제 확인: `ClearHistory`, `ClearHistoryCache` "Delete from cache", 상대에게서도 지우기 체크 | | ✅ (B1) 상대에게서도 지우기 체크, "Delete from cache" 🔴 | `DeleteChatsDialog` |
| 보관하면 알림(`ArchiveHidden` 등)·되돌리기 막대 `UndoView` | | ✅ 되돌리기 막대(B1), 보관함 숨김/고정 알림 | `UndoBar` |

### 25.6 보관함
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 목록 맨 위 "Archived Chats" 행(보관 아이콘 사진, 안 읽은 수), 당겨 내리면 보이는 숨김 보관함, 길게: `PinInTheList`/`HideAboveTheList`, `ArchiveSettings`, `HowDoesItWork` | ✅ 행, 길게 메뉴 셋 다, 숨기면 목록이 보관함 다음부터 시작(위로 당기면 보임) + 알림 `ArchiveHidden`/`ArchivePinned`, "어떻게 작동하나요?" = `ArchiveHintHeader1-3` | `ChatList.kt` `ArchiveHelpDialog` |
| 보관함 설정 `ArchiveSettingsActivity`: `ArchiveSettingUnmutedFolders` "Unmuted chats" → "Always keep archived", `ArchiveSettingUnmutedChats` "Chats from folders" → "Always keep archived", `NewChatsFromNonContacts` → `NewChatsFromNonContactsCheck` "Automatically archive" | 🟡 새 메시지 오면 보관 해제 `user.unarchive_on_message`(엔진) | 
| 보관된 스토리 `ArchivedStories` | ✅ 보관함 안 스토리 줄(숨긴 사람) + 내 보관 스토리 화면 (45장) |

### 25.7 검색 `SearchViewPager` / `FiltersView`
| 탭 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| `SearchAllChatsShort` "Chats" (대화·사람·최근 검색·전체 검색) | ✅ 최근(지우기 `ClearSearch`), 대화 이름, 사람(연락처), 메시지(이 기기 안). 전체(서버) 검색 ⛔(서버가 대화를 모름) | `ChatListSearch.kt` `ChatSearch` |
| `ChannelsTab` "Channels" (추천 채널, `NoChannelsTitle`) | 🟡 공개 공간 화면 따로 | `Spaces.kt` `PublicScreen` |
| `AppsTab` "Apps" (미니앱 봇) | 🔴 | |
| `SearchPosts` "Posts" / `PublicPostsTabs` "Public Posts" (해시태그) | 🔴 | |
| `SharedMediaTab2` Media / `SharedLinksTab2` Links / `SharedFilesTab2` Files / `SharedMusicTab2` Music / `SharedVoiceTab2` Voice | ✅ 모든 대화(이 기기에 있는 것)에서 종류별, 검색어로 거르기 | `SearchPager` |
| `DownloadsTabs` "Downloads" (받는 중·받은 것) | 🟡 받은 것 ✅, 받는 중 🔴 | `SearchPager` |
| 날짜·대화 필터 칩(`ArchiveSearchFilter` 등), 고르기 모드(`Forward`, `Delete`, 메시지로 가기) | 🔴 | |
| 최근 찾은 사람 줄(가로 사진), `ClearSearch` | 🟡 최근 대화 목록(세로) + 지우기 ✅, 가로 사진 줄 🔴 | `ChatSearch` |

---

## 26. 대화방 `ChatActivity`

### 26.1 위 막대 `ChatAvatarContainer` + 더보기 메뉴
| 항목 (키 = English) | 치수 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 뒤로, 사진 42dp(r=21, 주제 그룹은 r=16), 이름 18sp(유리 17.5), 아래 줄 14sp(유리 13.5): 접속/입력 중/멤버 수 | | ✅ 사진 42dp, 이름 17sp, 아래 13sp (🟡 1sp 차이) | `ChatScreen.kt` `ChatTopBar` |
| 통화 단추(1:1) `Call`, `VideoCall` | | ✅ 대화 머리 전화 단추, 프로필 전화·영상 / 그룹은 음성 채팅 | `ChatTopBar`, `ChatInfoScreen` |
| 더보기: 알림 하위 메뉴(13장 팝업) | | 🟡 대화 정보에서 | `ChatInfoScreen` |
| `Search` "Search" | | ✅ 둥근 검색 단추 | `ChatTopBar` |
| `TranslateMessage` "Translate" | | 🔴 | |
| `ReportChat` "Report" | | 🟡 메시지 신고만 | |
| `AddToContacts` / `ShareMyContactInfo` | | 🔴 | |
| `SetTimer` (비밀 대화 자동 삭제) | | 🟡 대화방 설정 | |
| `TopicViewAsTopics` / `SavedViewAsChats` | | 🔴 | |
| `SetWallpapers` "Set Wallpaper" (대화별) | | 🔴 | |
| `AddShortcut` "Add to Home screen" | | 🔴 | |
| `ClearHistory` "Clear history" | | 🔴 | |
| `LeaveConversationMenu`/`LeaveMegaMenu`/`LeaveChannelMenu`/`DeleteAndExit`, `DeleteChatUser` "Delete chat", `DeleteAndBlock` | | 🟡 나가기·조용히 나가기 | `ChatInfoScreen` |
| 봇: `BotSettings`, `BotHelp`, `ReportBot` | | 🔴 | |
| `Boost…`, 유료 `DirectRemoveFee`/`DirectChargeFee` | | 💰 | |
| 주제: `OpenAllTopics`, `CloseTopic` | | 🟡 주제 칩 | `GroupAdmin.kt` `TopicBar` |

### 26.2 위에 떠 있는 막대들
| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 고정 메시지 막대: `PinnedMessage` "Pinned Message"/`PreviousPinnedMessage`, 왼쪽 세로 구간 표시, 미리보기 그림, 누르면 다음, 목록 단추(전체 고정 보기 → `UnpinAllMessages`/`HidePinnedMessages`) | 🟡 막대·구간·다음 ✅, 미리보기 그림·전체 목록·숨기기 🔴 | `PinnedBar` |
| 모르는 사람 막대: `ReportSpamAndLeave`/`ReportSpam`, `AddContact`, `BlockContact`, `ShareMyContactInfo` | 🟡 메시지 요청 카드(수락/거절/차단) | `RequestBanner` |
| 실시간 위치 막대 | ✅ | `MediaCompose.kt` `LiveShareBar` |
| 예약 메시지 막대/화면 `ScheduledMessages` | ✅ | `Organize.kt` `ScheduledBar` |
| 그룹 통화 막대 | ✅ 음성 채팅·참가자 수·참여 | `GroupCallBarView` |
| 번역 막대 | 🔴 | |
| 주제 막대 | ✅ | `TopicBar` |

### 26.3 메시지 영역
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 날짜 줄(떠 있음), 안 읽은 메시지 줄 `UnreadMessages` | ✅ | `DaySeparator`, `DayChip`, `UnreadLine` |
| 말풍선 모서리 17dp(`SharedConfig.bubbleRadius`), 꼬리, 글 16sp | ✅ | `Bubble.kt`, `Dims.bubbleRadius` |
| 그룹: 보낸 사람 이름(이름 색 7종), 직함/관리자 표시, 사진 | 🟡 이름 색이 아바타 색 | `MessageBubble`, `nameColor` |
| 빈 대화 `NoMessages` / 인사 스티커 `NoMessagesGreetingsDescription` | 🟡 암호화 안내 카드 | `EmptyChat` |
| 아래로 단추(남은 수), @멘션 단추 `AccDescrMentionDown`, 반응 단추 `AccDescrReactionMentionDown` | 🟡 아래로 ✅, 멘션·반응 🔴 | `ChatScreen` |
| 밀어서 답장 | ✅ | `MessageBubble` draggable |
| 두 번 눌러 빠른 반응 | 🔴(우리는 답장) | |
| 대화 안 검색: 위아래, 사람으로 `SearchFrom`/`AccDescrSearchByUser`, 날짜로 `JumpToDate`, 목록/대화 `SearchAsList`/`SearchAsChat` | 🟡 글자 검색 ✅, 사람·날짜 🔴 | `ChatExtras.kt` `ChatSearchScreen` |
| 저장한 메시지 태그 `SavedTag*` (반응으로 태그, 태그로 거르기) | 🔴 | |
| 큰 이모지(1~3개) | ✅ | `bigEmoji` |
| 움직이는 이모지(누르면 전체 화면 효과 `EmojiAnimationsOverlay`) | 🔴 | |

### 26.4 메시지 길게 누르기 메뉴 (`OPTION_*`)
위에 빠른 반응 줄(`ReactionsContainerLayout`, 반경 72dp, 기본은 서버의 top reactions, 펼치면 전체 이모지·커스텀 이모지), 그 아래 "본 사람" 줄(`MessageSeenView`, `NobodyViewed`), 그 아래 메뉴.
우리: "읽은 사람"은 메뉴 항목(내 메시지, 그룹) → 목록 대화상자 `ReadByDialog` 🟡 (기준은 메뉴 위 한 줄, 읽은 시각 🔴).

| 항목 (키 = English) | 아이콘 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 빠른 반응 줄 + 펼치기 | | ✅ 최근+6개, "+" → 이모지 그리드 | `MessageBubble` DropdownMenu, `QUICK_REACTIONS` |
| 본 사람/읽은 시각 | | 🔴 (반응한 사람 보기는 ✅ `WhoReactedDialog`) | |
| `Reply` "Reply" | menu_reply | ✅ | |
| `ViewThread` "View Thread" / `ViewInTopic` | msg_viewreplies | 🟡 채널 댓글 ✅ | `Spaces.kt` `CommentsLink` |
| `Copy` "Copy" | msg_copy | ✅ | |
| `CopyLink` "Copy Link" (공개 메시지) | msg_link | 🔴 | |
| `TranslateMessage` "Translate" | msg_translate | 🔴 | |
| `Edit` "Edit" | msg_edit | ✅ | `EditDialog` |
| `PinMessage`/`UnpinMessage` | msg_pin | ✅ | |
| `Forward` "Forward" | msg_forward | ✅ | `ForwardDialog` |
| `Select` "Select" | | ✅ | |
| `SaveToGallery` / `SaveToDownloads` / `SaveToMusic` / `ShareFile` "Share" | msg_gallery, msg_download | 🟡 파일 저장(누르면) | `FileContent` |
| `SaveToGIFs` "Save to GIFs" | msg_gif | 🔴 | |
| `AddToStickers` / `AddToMasks` | msg_sticker | 🔴 | |
| `AddToFavorites` / `DeleteFromFavorites` (스티커) | msg_fave | 🔴 | |
| `Unvote` "Retract Vote", `StopPoll` "Stop Poll", `PollV2MenuViewStats` | msg_unvote | 🔴 | |
| `EditToDo`, `AddTasks` (할 일) | | 🔴 | |
| `MessageScheduleSend` "Send Now", `MessageScheduleEditTime` "Reschedule" (예약 화면) | msg_send, msg_calendar2 | 🟡 확인 필요 | `ScheduledBar` |
| `StopLiveLocation` "Stop Sharing Location" | | ✅ 막대에서 | `LiveShareBar` |
| `AddContactTitle`, `Call` (연락처·전화 메시지) | | 🔴 | |
| `CallBack`, `CallMessageReportProblem` (통화 기록 메시지) | | 🟡 통화 줄(발신·수신·부재중·취소·거절·시간) + 다시 걸기 ✅, 평가는 통화 끝 화면에서만(서버에 안 보냄) | `CallLineView` |
| `Retry` "Retry", `CancelSending` "Cancel sending" | msg_retry | ✅ | |
| `Delete` "Delete" (대화상자: 나만/모두에게, 그룹 관리자는 `BanUser`, `ReportSpam`, 해당 사람 메시지 모두 지우기) | msg_delete | 🟡 모두에게서 삭제·관리자 삭제·나만 지우기(삭제 대화상자 "…에게서도 삭제" 체크) ✅, 한꺼번에 처리 🔴 | `MessageExtras.kt` `DeleteMessageDialog` |
| `ReportChat` "Report" (사유 고르기 `ReportBottomSheet`) | msg_report | ✅ 사유 고르기(스팸·폭력·아동 학대·불법 약물·개인 정보·음란물·기타+설명) | `ReportDialog` |
| `OpenProfile` | msg_user_search | 🔴 | |
| `AddFactCheck`, `PremiumSpeedPromo`, 광고 `HideAd`/`ReportAd`/`RemoveAds`, 선물·유료 | | 💰/⛔ | |
| (우리만) 내 메모에 저장, 나중에 알림 | | ✅ | `onSaveToNotes`, `RemindDialog` |
| 글자 일부 고르기 → `QuoteSelectedPart` "Quote Selected Part" 등 | | ✅ 메뉴 "인용" → 일부 고르기 대화상자(엔진: 답장 원문에 있는 글만 인용, 1024자) | `QuoteDialog` |

### 26.5 고르기 모드 액션바(여러 메시지)
| `SaveToMusic`, `Edit`, `AccDescrTagMessage` "Edit Message Tag", `AddToFavorites`, `Copy`, `Forward`, `ShareFile`, `Delete` (48dp 단추) | 🟡 복사·전달·삭제 | `ChatExtras.kt` `SelectionBar` |
|---|---|---|

### 26.6 답장·인용·전달·링크 미리보기 시트 `MessagePreviewView`
| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 입력창 위 답장 줄(이름·글, 닫기) | ✅ | `Composer` replyTo |
| 답장 줄 누르면 시트: `MessageOptionsReplyTitle` "Reply to Message", `QuoteSelectedPart`/`SelectSpecificQuote`, `ClearQuote`, `ReplyToAnotherChat` "Reply in Another Chat", `DoNotReply`/`DoNotQuote`, `ApplyChanges` | 🟡 인용 답장 ✅, 다른 대화에 답장 ✅(원문 이름·글·대화 이름을 보낸 사람이 복사해 같이 보냄 — 받는 쪽은 확인 못 함, 표시만), 답장 옵션 시트 자체 🔴 | `Composer`, `ExtReplyQuote`, `ChatPickDialog` |
| 인용 표시(말풍선 안 `QuoteSpan`, 세로 줄 + 따옴표 아이콘) | ✅ 인용 엔티티(`blockquote`): 3dp 줄·배경 10/12%·모서리 5·14sp·따옴표 표시(ChatMessageCell.java:14083-14156), 펼치는 인용(`expandable_blockquote`, 3줄로 접힘 + 화살표, QuoteSpan.COLLAPSE_LINES), 예전 `> ` 서식·답장 인용도 그대로 | `RichBubble.kt` `QuoteBox`, `ChatExtras.kt` `messageText`, `ReplyQuote` |
| 답장 미리보기 줄 `ReplyMessageLine` (색 막대, 이름 색, 무늬 이모지) | 🟡 단색 막대 | `ReplyQuote` |
| 전달 시트: `ShowSendersName`/`HideSendersName`, `ShowSenderNames`/`HideSenderNames`, `ShowCaption`/`HideCaption`, `ChangeRecipient`, `DoNotForward` | 🔴 | |
| 입력창 위 링크 줄(`GettingLinkInfo`, 사이트 이름/제목/설명, 닫기) + 링크 미리보기 시트: `MessageOptionsLinkTitle` "Link Preview", `MessageOptionsLinkSubtitle`, `LinkAbove`/`LinkBelow`, `LinkMediaLarger`/`LinkMediaSmaller`, `ApplyChanges`, `DoNotLinkPreview` | ✅ 보내는 기기가 페이지를 직접 가져옴(서버는 링크를 모름; 사이트는 보내는 사람 주소를 봄), 사진은 1280px JPEG로 다시 그려 암호화 첨부, 받는 쪽은 서버에서만 받음. 말풍선 카드: 3dp 줄·사이트/제목 14 굵게·설명 14·큰 사진 또는 48dp 작은 사진(`ChatMessageCell` 7347). 영상 미리보기(`LinkVideoLarger`) 🟡 사진만, 카드가 글 아래일 때 시간이 카드 위에 붙음(기준은 카드 아래) 🟡 | `LinkPreviewUi.kt`, `LinkPreviews.kt`, `tree-client/src/link_preview.rs` |
| 전달된 메시지 표시 "Forwarded from …" | 🟡 "전달된 메시지"(누구에게서인지 없음) | `MessageBubble` |

### 26.7 입력창 `ChatActivityEnterView`
| 항목 (키 = English) | 치수 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 이모지 단추 `AccDescrEmojiButton` (키보드↔이모지 바뀜) | 48dp | ✅ | `Composer` |
| 입력란 18sp, 안내 `TypeMessage` "Message", 채널 `ChannelBroadcast` "Broadcast"/`ChannelSilentBroadcast`, 주제 `TypeMessageIn`, 댓글 `Comment`, 캡션 `Caption` | 18sp | 🟡 16sp, "메시지"만 | `Composer` BasicTextField |
| 첨부 단추 `AccDescrAttachButton` | | ✅ | |
| 마이크/동그란 영상 전환 단추 `AccDescrVoiceMessage`/`AccDescrVideoMessage` (눌러서 바꿈, 길게 녹음, 위로 밀어 고정, 왼쪽 밀어 취소, 일시정지·자르기 `VoicePauseHint`, 한 번 듣기 `AccActionOnceActivate`) | | 🟡 눌러서 녹음·보내기·취소 ✅, 영상 모드·밀기·고정·한 번 듣기 🔴 | `Voice.kt` `RecordingBar` |
| 보내기 단추 길게: `SendWithoutSound` "Send without sound", `ScheduleMessage` "Schedule message"/`SetReminder` (저장한 메시지), `SendWhenOnline` "Send When Online" | | ✅ 조용히·예약·접속하면 보내기(1:1, 상대 마지막 접속이 보이고 지금 오프라인일 때; 상대의 접속 알림·입력 중이 오면 이 기기에서 보냄) | `Composer` sendMenu, `schedule.rs` |
| 보내기 전 미리보기 + 메시지 효과 `MessageSendPreview` | | 🔴 | |
| 채널 알림 끄고 보내기 종 단추 `notifyButton` (`AccDescrChanSilentOn/Off`) | | 🔴 | |
| 예약 메시지 단추 `ScheduledMessages` (시계) | | 🟡 막대로 | `ScheduledBar` |
| 봇 키보드/명령 단추 `AccDescrBotKeyboard`/`AccDescrBotCommands`, 봇 메뉴 단추 | | 🟡 메시지 아래 인라인 버튼 ✅ (기준 값 44dp·간격 4/5·모서리 6.75·15 Medium, `ChatMessageBotButtons.java:75-157`), 답장 키보드·메뉴 단추 🔴 | `Spaces.kt` `InlineKeyboard` |
| 보내는 사람 고르기 `AccDescrSendAs` (채널로 보내기) | | 🔴 | |
| 선물 단추 `GiftPremium`, 제안 단추, AI 단추 `AIEditor`, 글 편집기 `ArticleEditor` | | 💰/🔴 | |
| 수정 중 `EditMessage` 완료 단추 | | 🟡 대화상자로 수정 | `EditDialog` |
| 서식 메뉴(글 고르면): 굵게·기울임·고정폭·취소선·밑줄·가림·인용·링크·날짜 | | ✅ 입력창이 진짜 서식 편집기(기호 없이 칸 안에 바로 보임, EditTextCaption): 글 고르면 이모지 단추가 연필로 바뀌고 메뉴(기준 순서 Quote·Spoiler·Bold·Italic·Mono·Strikethrough·Underline·Create Link·Date·Regular, ChatActivity.java:28480-28527), 링크 만들기 대화상자(URL·붙여넣기), 날짜 넣기(Add Date), 인용 3줄 넘으면 접기 단추, 스포일러 입자, 보낼 때 `**`·`__`·`\|\|`·`~~`·`` ` ``·```` ``` ```` 변환(MediaDataController.getEntities), 엔티티로 보냄(엔진 `entities.rs`, 양쪽 검사), 수정·전달·앱 안 복사/붙여넣기에도 서식 유지, 사진 설명도 같은 편집기. 🟡 날짜 메뉴는 "날짜 복사"만(달력 추가·알림 설정 🔴), 코드 색은 기준 색 + 우리 간단 토큰 분석(기준은 libprisma), 임시저장(초안)엔 서식 안 남음, 주제(토픽)·예약·접속하면 보내기는 서식 없이 | `Formatting.kt`, `RichText.kt`, `RichBubble.kt`, `crates/tree-client/src/entities.rs` |
| @멘션 고르기, /명령, 해시태그 제안, 이모지 제안 `SuggestEmojiView` | | 🟡 @멘션만 | `MentionBar` |
| 제한 안내 `SendPlainTextRestrictionHint`, 느린 모드 남은 시간 | | 🟡 채널 "관리자만" 안내 | `Composer` |

### 26.8 첨부 메뉴 `ChatAttachAlert` (아래 시트, 단추 줄)
순서(일반 대화): Gallery → File → (Money) → Location → (Article) → Poll → Contact → Music → Checklist → Replies(1:1 비즈니스) → 미니앱 봇들.
색: `chat_attachGalleryBackground` 459DF5, `AudioBackground` EB6060, `ContactBackground` F2C04B, `LocationBackground` 60C255, `PollBackground` F2C04B.

| 단추 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| `ChatGallery` "Gallery" — 사진 격자(카메라 칸 맨 앞, `TapForVideo` "Tap for photo, hold for video"), 여러 장 고르기·번호, 더보기 메뉴: `AttachMediaPreviewButton`, `OpenInExternalApp`, `SendWithoutCompression`/`SendAsFile(s)`, `SendWithoutGrouping`, `EnablePhotoSpoiler`/`DisablePhotoSpoiler` "Hide with spoiler", `SendInHighQuality`/`SendInStandardQuality`, 유료 `PaidMediaButton` | 🟡 여러 장(최대 10) 고르기·보내기 시트(설명·압축 없이/파일로·묶어서·스포일러)·앨범 격자 표시·스포일러 흐림 ✅(PC), 한 장은 편집기 ✅. 안드로이드는 아직 한 장씩(SDK 없어 미빌드), 앱 안 사진 격자·카메라 칸·영상 🔴 | `MediaSend.kt`, `PhotoEditor.kt` |
| (우리만) 한 번 보기 | ✅ | `AttachSheet` "한 번 보기" |
| `ChatDocument` "File" — `RecentFiles` "Recent files", 갤러리에서, 내부 저장소, 음악, 정렬 `RecentFilesAZ` | 🟡 시스템 파일 고르기 | `AttachSheet` "파일" |
| `ChatLocation` "Location" — 지도(종류 `Map`/`Satellite`/`Hybrid`), 현재 위치 보내기, 실시간 위치(15분/1시간/8시간), 근처 장소 `NoPlacesFound`, 검색 | 🟡 현재 위치·실시간 ✅, 지도 고르기·장소 🔴 | `PlaceDialog` |
| `Poll` "Poll" — 질문·선택지 + `PollV2ShowWhoVoted` "Show Who Voted"(익명 반대), `PollV2AllowMultipleAnswers`, `PollV2AllowRevoting`, `PollV2AllowAddingOptions`, `PollV2ShuffleOptions`, `PollV2SetCorrectAnswer`(퀴즈) + `AddAnExplanationHeader`, `PollV2HideResults`, `PollV2PollDuration`/`PollV2PollEnds`, `PollV2LimitByCountry` | ✅ 기준 행 순서·기본값 그대로: 투표한 사람 보이기·여러 답·선택지 추가(누가 추가했는지 표시)·다시 투표·섞기(사람마다 순서)·정답(해설)·기간 제한(1/3/8/24/72시간)+결과 숨기기. 채널은 익명·추가 없음. 🔴 설명 줄·직접 날짜·나라/구독자 제한(채널 공개 기능) | `PollDialog`, `PollContent`, `polls.rs` |
| `AttachContact` "Contact" | ✅ 내 연락처 고르기 → 연락처 카드(이름·"메시지 보내기"), 첨부 순서도 기준과 같게 | `ContactPickDialog`, `ContactContent` |
| `AttachMusic` "Music" — `AudioSearchLocal`, `AudioSearchChats`, `AudioSearchGlobal` | 🟡 음악 칸 → 오디오 파일 고르기 → 음악 줄(제목·크기) ✅, 기기 음악 목록·검색·앱 안 재생(mp3) 🔴 | `AttachSheet`, `FileContent` |
| `Todo` "Checklist" — `TodoTitle`, `TodoNewTask`, `TodoAllowAddingTasks`, `TodoAllowMarkingDone` | ✅ 만들기·완료 표시(누가)·할 일 추가, 권한 규칙은 받는 기기마다 검사 (`checklist.rs`) | `TodoDialog`, `TodoContent` |
| `AttachQuickReplies` "Replies" | 💰(비즈니스) | |
| `AttachArticle` "Article" | 🔴 | |
| `ChatSticker` / `ChatEmoji` / `ChatLink` (스토리·특수 모드) | 🔴 | |
| (우리만) 일정 `EventDialog` | ✅ | `AttachSheet` "일정" |
| 캡션 입력(사진 아래), 캡션 위/아래 | 🔴 | |

### 26.9 이모지·스티커·GIF 패널 `EmojiView`
아래 탭 3개(이모지 / GIF / 스티커), 위에 팩 줄(`EmojiTabsStrip`), 검색칸.

| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 이모지 탭: 최근(`RecentlyUsed`, 최대 48개 `MAX_RECENT_EMOJI_COUNT`) + 8묶음 `Emoji1` "Smileys and people", `Emoji2` "Animals and nature", `Emoji3` "Food and drink", `Emoji4` "Activity", `Emoji5` "Travel and places", `Emoji6` "Objects", `Emoji7` "Symbols", `Emoji8` "Flags" | ✅ (B3) 기준 `EmojiData.dataColored` 8묶음·순서 그대로(국기 포함, 1,873개), 한 줄로 이어진 격자(칸 45dp, 이모지 32dp, 묶음 제목 27dp), 위 36dp 묶음 아이콘 줄(Material 대용), 최근 = 쓴 횟수 순 48개·기본 34개(`DEFAULT_RECENT`)·길게 눌러 지우기, 시스템 이모지 글꼴 | `EmojiPanel.kt` `EmojiPage`, `EmojiData.kt`, `Look.addRecentEmoji` |
| 피부색 고르기(길게 누르면 `EmojiColorPickerWindow`, 5색 + 두 사람 이모지는 각각 `CompoundEmoji`) | ✅ 한 사람 6칸(없음+5색, 고르면 보냄·기억), 두 사람 = 기준 앱처럼 악수(🤝/🫱‍🫲)만 손마다 2줄. 커플 이모지는 기준 앱도 고르기 없음 / 끌어서 고르기 대신 누르기 | `EmojiPanel.kt` `SkinTonePicker`, `addColorToCode`, `Look.emojiColor` |
| 이모지 검색(키워드, `EmojiSuggestions`) | ✅ 키워드 앞부분 일치·최근 먼저·짧은 키워드 먼저(기준 정렬), 키워드는 Unicode CLDR(ko·en, 국기 나라 이름 포함, 기기 안에 넣음), `NoEmojiFound` / 기준 앱 서버 키워드·검색칸 안 이모지 분류(서버 이모지 그룹) 🔴 | `EmojiKeywords.kt`, `resources/emoji/keywords-*.tsv` |
| 커스텀 이모지 팩 줄(설치한 팩·추천 `FeaturedEmojiPacks`), 프리미엄 잠금 | 🔴 엔진은 이모지 팩을 반응에만 씀(글 안 커스텀 이모지 없음) → 이모지 탭에 안 넣음. 관리는 설정 "Emoji" | |
| GIF 탭: 저장한 GIF(최근), `FeaturedGifs` "Trending GIFs", 이모지 분류 칩(`gifSearchEmojies`), 검색(기준 앱은 @gif 인라인 봇), `NoGIFsFound` | ✅ (B3) 보낸 GIF 저장(200개, 프리미엄 400, 기기에 사본 → 중계 없이 다시 보냄)·인기 = 빈 검색(서버 중계 `q=`)·검색칸 안 최근/인기/10개 이모지 칩·100dp 줄 배치·`NoGIFsFound` / 움직이는 미리보기 🟡(첫 장면) | `StickerPages.kt` `GifPage`, 엔진 `sticker_lists.rs`, 서버 `relay.rs` |
| 스티커 탭: `FavoriteStickersShort` "Favorites", `RecentStickersShort` "Recent"(`ClearRecentStickersAlertTitle`), `PremiumStickersShort`, `FeaturedStickersShort` "Trending", `CurrentGroupStickers` "Group Stickers", 설치한 팩마다 탭, 설정 단추, 검색 `NoStickersFound` | 🟡 즐겨찾기(5개, 프리미엄 200, 넘으면 오래된 것 교체)·최근(30개, 즐겨찾기 빼고, X로 지우기)·팩마다 제목(누르면 팩 시트)·위 36dp 줄(33dp 칸, 팩 그림 26dp)·설정 단추·검색(이모지 키워드+팩 이름)·`NoStickersFound` ✅ / 추천·프리미엄 스티커·그룹 스티커 🔴 (서버 목록·그룹 팩 없음). 목록은 이 기기에만(기준 앱은 서버 동기화) | `StickerPages.kt` `StickersPage`, `StickerLists.kt`, 엔진 `sticker_lists.rs` |
| 제한 안내 `AttachStickersRestricted`, `AttachGifRestricted` | 🟡 GIF 단추 숨김 | `RichChats.gifAvailable` |
| 패널 펼치기(전체 높이) `AccDescrExpandPanel` | 🔴 (300dp 고정 — 기준은 키보드 높이, 기본 200dp) | |
| 아래 막대 48dp: 검색(왼쪽)·이모지/GIF/스티커 아이콘(가운데, 3dp 표시)·지우기 또는 스티커 설정(오른쪽), 마지막 탭 기억 | ✅ (B3) | `EmojiPanel.kt` |
| 스티커 미리보기(길게 누르면 크게 `ContentPreviewViewer`, 보내기/즐겨찾기/조용히 보내기) | 🟡 어둡게(0x71·180), 크기 짧은 변/1.8(GIF는 −40dp), 위에 이모지, 메뉴 Send Sticker / Add to·Delete from Favorites / View Pack / Delete from Recent, GIF는 Send GIF / Delete·Save to GIFs ✅ / `SendWithoutSound`·`Schedule` 🔴 (엔진에 소리 없는·예약 스티커/GIF 없음), 끌어서 다른 스티커 보기 🔴 | `StickerPages.kt` `ContentPreview` |

### 26.10 스티커 팩 시트 `StickersAlert` / 이모지 팩 시트 `EmojiPacksAlert` / 추천 `TrendingStickersAlert`
| 항목 | 우리 상태 |
|---|---|
| 팩 격자, 추가 `AddStickersCount`/제거 `StickersRemove`, 메뉴 `StickersShare`, `CopyLink`, 내 팩이면 `StickersReorder`, `EditName`, `Delete` → `StickersDeleteForEveryone`/`StickersRemoveForMe`, `EditStickers` | 🟡 시트(제목·5칸 82dp 격자·아래 "Remove N stickers" 빨강 / 보관한 팩이면 "Add N stickers")·Copy Link ✅ (`StickersScreen.kt` `StickerPackSheet`) / Share·내 팩 편집(이름·지우기·모두에게서 지우기) 🔴, 링크로 설치는 BotFather(`install_sticker_pack`) |
| 스티커 팩 가져오기 `ImportStickers*` | 🔴 (정원사 /newpack ✅) |

### 26.11 반응
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 말풍선 아래 반응 알약(이모지·수·보낸 사람 작은 사진), 누르면 넣기/빼기, 길게 = 누가 | ✅ (작은 사진 🔴) | `MessageBubble` reactions Row, `WhoReactedDialog` |
| 커스텀 이모지 반응, 스티커 반응, 유료 별 반응 | 🟡 엔진 `react_sticker` ✅ 화면 🔴 / 별 💰 | |
| 반응 효과 애니메이션 `ReactionsEffectOverlay` | 🔴 | |

---

## 27. 프로필(사람) `ProfileActivity` (userId)

머리: 큰 사진(당겨서 펼침, 여러 장 넘기기), 이름, 접속 상태, 이모지 상태, 프로필 색 배경. 액션 단추 줄 `ProfileActionsView`(아이콘 24dp).

| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 액션 단추: `ProfileActionsMessage` Message, `ProfileButtonMute`/`ProfileButtonUnmute`, `ProfileActionsCall` Call, `ProfileActionsVideo` Video, `ProfileActionsGift` Gift, `ProfileActionsShare` Share, `ProfileActionsStop`(봇), `ProfileActionsReport` | 🟡 메시지·알림 끄기·검색·나가기 4개 | `People.kt` `ChatInfoScreen` `InfoAction` |
| `PhoneMobile` "Mobile" / 번호 | ⛔ | |
| `UserBio` "Bio" | ✅ 상대가 규칙대로 보낸 소개 | `AccountScreens.kt` `PeerAboutCard` |
| `Username` @아이디(누르면 `ProfileCopyUsername`, `QrCode`) | ⛔ 서버가 아이디 해시만 알아 상대 아이디를 모름 | |
| `ContactBirthday` 생일 | ✅ (연도 있으면 나이) | `PeerAboutCard` |
| 비즈니스 영업시간·위치 | 💰 | |
| 메모 `note` (연락처 메모 `AddNotes`) | 🔴 | |
| 개인 채널 행 | 🔴 | |
| `Notifications` 행(액션 단추 없을 때) | ✅ 대화 정보 "알림" 행 → 13장 | `ChatNotifyRow` |
| 비밀 대화: `MessageLifetime` "Self-Destruct Timer", `EncryptionKey` "Encryption Key" | ✅ 안전 번호(숫자·QR) / 🟡 사라지는 메시지 | `SafetyScreen`, 대화방 설정 |
| `Unblock` 행 | ✅ 차단/차단 해제 행 | `ChatInfoScreen` |
| `AddToContacts` "Add to contacts" | 🔴 (연락처는 대화로 생김) | |
| 봇: `AddToGroupOrChannel`, `BotProfilePermissions`(위치·생체·이모지 상태), `ProfileBotOpenApp` | 🔴 | |
| 더보기 메뉴: `AddContact`, `ShareContact` "Share contact", `BlockContact`/`Unblock`, `EditContact`, `DeleteContact`, `StartEncryptedChat`, `ProfileSendAGift`, `DisableSharing`/`EnableSharing`, `AddShortcut`, `BotShare`, `ReportBot`, `DeleteAndBlock`, `BotRestart`, `BotPrivacyPolicy` | 🟡 차단, 캡처 막기, 고정, 내보내기 행 | `ChatInfoScreen` |
| 공유 미디어 탭(29장) | 🟡 | |
| 공통 그룹 `SharedGroupsTab2` | 🔴 | |
| (우리만) 안전 번호, 화면 캡처 막기, 목록 위 고정, 대화 내보내기, 이 방에서 내 이름 | ✅ | `ChatInfoScreen` |

### 27.1 내 프로필(프로필 탭) `ProfileActivity(myProfile)` / `ProfileActivity2`
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 액션: `ProfileActionsEditPhoto2` "Set Photo", `ProfileActionsEditUsername` "Username", `ProfileActionsEditInfo` "Edit Info", `Settings`, `ProfileActionsAddStory` | ✅ 사진 설정·정보 수정·설정 3개 | `ProfileScreen` `ActionCard` |
| 메뉴: `EditInfo`, `AddPhoto` "Set new photo", `ProfileColorEdit` "Change profile color", `ProfileUsernameEdit`, `ProfileCopyLink` "Copy link to profile", `LogOut` | 🟡 링크 복사·새로 만들기(QR) | `ProfileScreen` QR 카드 |
| 사진 메뉴: `SetAsMain`, `SaveToGallery`, `EditPhoto` "Open in editor", `Delete` | 🟡 길게 = 사진 지우기 | |
| 스토리 탭(`ProfileStories` "Posts", `ProfileArchivedStories`), 선물 탭 `ProfileGifts`, 저장 음악 | 스토리 ✅(45장 `ProfileStoriesCard`) / 선물 💰 / 저장 음악 🔴 | |

## 28. 프로필(그룹) `ProfileActivity` (chatId, 그룹)
| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 액션 단추: Message/`ProfileActionsDiscuss`, Mute, `ProfileActionsVoiceChat` Voice Chat, `ProfileActionsJoin` Join, `ProfileActionsLeave` Leave, Report | 🟡 4개 | `InfoAction` |
| `DescriptionPlaceholder` 설명 | 🔴 | |
| 공개 링크(t.me/…) / `AttachLocation` 위치 | 🔴 (공개 공간은 따로) | |
| `Notifications` | ✅ 대화 정보 "알림" 행 → 13장 | `ChatNotifyRow` |
| 멤버 머리 `ChannelMembers` + `AddMember` "Add Member" + 멤버 목록(직함 "owner"/"admin", 접속 상태) | ✅ 멤버 탭 | `ChatInfoScreen` MEMBERS |
| 관리자에게: `SubscribeRequests`, `ChannelAdministrators`, `ChannelBlacklist` "Removed Users", `ChannelAdminSettings` | 🟡 관리 카드(역할·환영·기록·봇·링크) | `GroupAdmin.kt` `AdminCard` |
| 더보기: `EditInfo`(연필 → 30장), `SearchMembers`, `StartVoipChat`, `Statistics`, `OpenChannelArchiveStories`, `AddShortcut`, `LeaveMega` "Leave Group", `DeleteMega` "Delete Group", `DeleteAndExit` | 🟡 이름 바꾸기(연필), 나가기 | `ChatInfoScreen` rename |
| (우리만) 가입 요청 카드, 대화방 설정(기능 스위치 목록), 이 방에서 내 이름 | ✅ | `JoinRequestsCard`, `chatFeatureName` |

## 29. 프로필(채널)
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 액션: Join/Mute/`ProfileActionsLiveStream`/Gift/Share/Leave/Report | 🟡 | `InfoAction` |
| `ChannelSubscribers` "Subscribers"(관리자만 목록), `ChannelAdministrators`, `ChannelBlacklist`, `ChannelStars` "Balance" 💰 | 🟡 구독자 수 표시 ✅, 목록 관리자만 🟡 | `ChatInfoScreen` |
| `ViewDiscussion` "View discussion" | ⛔ 댓글은 채널 안 | `CommentsScreen` |
| `LeaveChannel`, `ChannelDelete` "Delete Channel" | 🟡 나가기만 | |
| 추천 채널 `SimilarChannelsTab` | 🔴 | |

## 30. 공유 미디어 탭 `SharedMediaLayout`
| 탭 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| `GroupMembers` "Members" | ✅ | `InfoTab.MEMBERS` |
| `SharedMediaTab2` "Media" (사진·영상 격자, 확대·축소 핀치, 날짜 달력 `CalendarActivity`) | 🟡 사진·영상 3칸 격자 ✅, 달력·핀치 🔴. 탭은 내용 있을 때만(6836-6876) | `MediaGrid` |
| `SharedFilesTab2` "Files" | ✅ | `InfoTab.FILES` |
| `SharedLinksTab2` "Links" | ✅ (주소만, 미리보기 카드 🔴) | `InfoTab.LINKS` |
| `SharedVoiceTab2` "Voice" (음성·동그란 영상) | ✅ 목록 | `SearchAndMedia.kt` `SharedMediaList` |
| `SharedMusicTab2` "Music" | ✅ 목록 | `SharedMediaList` |
| `SharedGIFsTab2` "GIFs" | ✅ 격자 | `SharedMediaList` |
| `SharedGroupsTab2` "Groups" (공통 그룹) | 🔴 | |
| `ProfileStories` "Posts" / `ProfileArchivedStories` | ✅ (45장) | |
| `SavedDialogsTab` "Chats" / `SavedMessagesTab2` "Saved" (저장한 메시지) | 🔴 | |
| `SimilarChannelsTab` / `SimilarBotsTab` / `ProfileBotPreviewTab` | 🔴 | |
| `ProfileGifts` "Gifts" | 💰 | |
| `SharedPollTab` "Polls" | 🔴 | |
| 탭 안 고르기 모드(전달·삭제·메시지로 가기) | 🔴 | |

---

## 31. 그룹·채널 편집 `ChatEditActivity`

| 순서 | 항목 (키 = English) | 아이콘 | 우리 상태 | 우리 위치 |
|---|---|---|---|---|
| 1 | 사진 + `ChatSetPhotoOrVideo` "Set Photo or Video"/`ChatSetNewPhoto` | msg_addphoto | ✅ 사진 정하기·지우기(암호화 첨부, 참조는 MLS 설정 `look.photo`, change_info 권한), 대화 목록·편집 화면에 표시. 동영상 사진 🔴 | `GroupPages.kt` `GroupPhotoRow`, `rights.rs` `set_group_photo` |
| 2 | 이름 `GroupName` / `EnterChannelName` | | ✅ | `GroupManage.kt` EditPage |
| 3 | 설명 `DescriptionOptionalPlaceholder` | | ✅ 255자 | EditPage |
| 4 | `GroupType`/`ChannelType` → 32장 | msg_groups | ✅ 행 → 종류 화면(값: 비공개/방송 그룹) | `GroupTypePage` |
| 5 | `LinkedChannel`/`Discussion` | msg_discuss | ⛔ 댓글은 채널 안 | |
| 6 | `PostSuggestions` (채널) | | 💰 | |
| 7 | 모양 `ChangeGroupAppearance` "Appearance & Emoji"/`ChangeChannelNameColor2` "Appearance" → 40장 | menu_edit_appearance | ✅ | `GroupLookPage` |
| 8 | `ChannelAutotranslation` "Auto-Translate Messages" | msg_translate | 🔴 번역 엔진 없음(서버가 내용을 모름 — 기기 안 번역 필요) | |
| 9 | `ChatHistoryShort` "Chat History" | msg_discuss | ✅ 보임/숨김 | EditPage |
| 10 | `ChannelSignMessages` "Sign Messages" (채널) | msg_signed | ✅ 편집·관리자 화면 스위치 | EditPage, `AdminsListPage` |
| 11 | `ChannelTopics` "Topics" + `ForumToggleDescription` | msg_topics | ✅ 스위치 + 주제 목록 행 | EditPage |
| 12 | `Reactions` → 37장 | msg_reactions2 | ✅ | `ReactionsPage` |
| 13 | `WelcomeMessage` "Welcome Message" | menu_welcome_messages | ✅ | EditPage |
| 14 | `ChannelPermissions` "Permissions" → 34장 | msg_permissions | ✅ | `MemberPermissionsPage` |
| 15 | `InviteLinks` "Invite Links" → 35장 | msg_link2 | ✅ | `InviteLinksPage` |
| 16 | `ChannelAdministrators` "Administrators" → 34장 | msg_admins | ✅ | `AdminsListPage` |
| 17 | `ChannelMembers`/`ChannelSubscribers` | msg_groups | ✅ → 멤버 화면 | `MembersListPage` |
| 18 | `MemberRequests` "Member Requests" → 38장 | msg_requests | ✅ 카드 | `JoinRequestsCard` |
| 19 | `ChannelBlacklist` "Removed Users" | msg_user_remove | ✅ | `BannedPage` |
| 20 | `GroupStickers` "Group Stickers" | msg_sticker | 🔴 (그룹 스티커 팩 설정 없음) | |
| 21 | `StatisticsAndBoosts` | msg_stats | 🔴/💰 | |
| 22 | `EventLog` "Recent Actions" → 36장 | msg_log | ✅ | `GroupAdminScreen("log")` |
| 23 | `ChannelAffiliatePrograms` | | 💰 | |
| 24 | `DeleteAndExitButton` / `ChannelDelete` (빨강) | | ✅ | EditPage |
| 봇 편집 | `BotEditIntro` 등 | | 🟡 정원사 명령으로 | `GardenerScreen.kt` |
| (우리만) | 역할, 봇 추가, 초대 링크 모두 취소, 소유자 자동 승계 | | ✅ | `AdminCard`, `chat.owner_succession` |

## 32. 그룹·채널 종류 `ChatEditTypeActivity`
| 항목 (키 = English) | 우리 상태 |
|---|---|
| `GroupTypeHeader`/`ChannelTypeHeader`: `MegaPrivate`/`MegaPublic`, `ChannelPrivate`/`ChannelPublic` + 설명 | ✅ 화면·문구(`GroupTypePage`). 공개로 바꾸기 ⛔ — 끝단 암호화(MLS) 대화는 공개가 될 수 없음(`chat.private_to_public` 영구 잠금), 누르면 이유 + "공개 공간"으로 |
| 공개: `ChannelLinkTitle` "Permanent link" 입력 + 검사(`LinkChecking` …), `UsernamesChannelHeader` | ⛔ 위와 같은 이유(공개 공간은 `Spaces.kt`에서 따로) |
| 비공개: `ChannelInviteLinkTitle` "Invite Link" (복사·공유·QR·취소) + `MegaPrivateLinkHelp` + `ManageInviteLinks` | ✅ 기본 링크 상자(복사·공유=복사·QR·취소하면 새 링크 `RevokeAlertNewLink`) — 기기 공유 시트 🔴(PC는 복사) | 
| `SavingContentTitle`: `RestrictSavingContent` + `RestrictSavingContentInfoGroup` | ✅ (`chat.forwarding` 끔 + `chat.screenshot_block` 켬) |
| (가입 관련 `ChannelSettingsJoinToSend`, `ChannelSettingsJoinRequest` — 공개 그룹) | ⛔ 공개 그룹 없음 / 가입 승인은 링크별(35장) |

## 33. 관리자 권한·멤버 제한 `ChatRightsEditActivity`
관리자(`EditAdminWhatCanDo`), 멤버 예외(`UserRestrictionsCanDo`). 모든 권한은 MLS 그룹 설정(`admin_rights`, `member_deny`, `exceptions`)에 있고, **모든 멤버 기기가 커밋마다 검사**(`tree-core/src/group_rights.rs` `authorize`, PROTOCOL.md 6.11.4). 화면 `GroupRights.kt` `AdminRightsPage`/`MemberRestrictPage`, 순서는 `ChatRightsEditActivity.java:1384-1472`.

| 권한 (키 = English) | 대상 | 우리 상태 | 엔진 |
|---|---|---|---|
| `EditAdminChangeGroupInfo` / `EditAdminChangeChannelInfo` | 관리자 | ✅ 이름·설명·모양·기능 설정 | `change_info` |
| `EditAdminPostMessages` (채널) | 관리자 | ✅ 받는 기기도 검사 | `post_messages` |
| `EditAdminEditMessages` "Edit Messages of Others" | 관리자 | ✅ 다른 관리자 게시물 수정, 받는 기기 검사 | `edit_messages`, `edit_post` |
| `EditAdminDeleteMessages`/`EditAdminGroupDeleteMessages` | 관리자 | ✅ | `delete_messages` |
| `ChannelManageMessages` 묶음(채널) | 관리자 | 🟡 묶음 펼침 없이 세 줄로 | |
| `ChannelManageStories`, `EditAdminPostStories/EditStories/DeleteStories` | 관리자 | ✅ 엔진 권한 비트 + 권한 화면 세 줄 (45장) | |
| `EditAdminBanUsers` | 관리자 | ✅ 내보낸 사람·제한·예외·멤버 권한·느린 모드 | `ban_users` |
| `EditAdminAddUsersViaLink`/`EditAdminAddUsers` | 관리자 | ✅ | `invite_users` |
| `EditAdminPinMessages` | 관리자 | ✅ | `pin_messages` |
| `ManageTopicsPermission` | 관리자 | ✅ (주제 켜졌을 때 줄 보임) | `manage_topics` |
| `StartVoipChatPermission` "Manage Live Streams" | 관리자 | 🟡 권한만 저장 — 통화 없음(43장) | `manage_call` |
| `EditAdminSendAnonymously` | 관리자 | ✅ 메시지를 그룹 이름으로 표시(표시 규칙, MLS는 기기를 앎) | `anonymous` |
| `EditAdminAddAdmins` | 관리자 | ✅ 자기가 지정한 관리자만 편집, 가진 권한만 줌 | `add_admins` |
| `EditAdminUserManageWelcomeMessages` | 관리자 | ✅ 권한 저장(환영 메시지 설정은 change_info 커밋) | `manage_welcome_messages` |
| `EditAdminManageDirect`, `EditAdminProcessJoinRequests` | 관리자/봇 | ⛔ 채널 DM·가드 봇 없음 | |
| `EditAdminEditTags` "Edit Member Tags" | 관리자 | ✅ 역할(멤버 태그) 편집 | `manage_ranks` |
| `EditAdminRank` "Custom title" (16자) + `EditAdminRankInfo` | 관리자 | ✅ 멤버 목록·관리자 목록에 표시 | `admin_rights.t` |
| 새 관리자 기본 권한 = 내 권한 − 관리자 추가·익명 (`ChatRightsEditActivity.java:277-293`) | | ✅ `default_admin_rights` | |
| `EditAdminCantEdit` / `UserRestrictionsCantModify*` | | ✅ 잠긴 스위치 누르면 이유 | |
| `EditAdminRemoveAdmin` "Dismiss Admin" | | ✅ | `dismiss_admin` |
| `EditAdminGroupTransfer`/`EditAdminChannelTransfer` + `EditAdminTransferReadyAlertText` → `EditAdminTransferChangeOwner` | | ✅ (모든 권한 가진 관리자에게만 줄 보임, 기준 `hasAllAdminRights`). 2단계 인증 확인(`EditAdminTransferAlertText1..3`) ⛔ 클라우드 비밀번호 없음 — 대신 MLS 커밋 서명 | `transfer_ownership` |
| `UserRestrictionsSend` "Send Messages" | 멤버 | ✅ 받는 기기도 버림 | `send_plain` |
| `UserRestrictionsSendMedia` + 하위 사진·동영상·파일·음악·음성·동영상 메시지·스티커&GIF·투표·링크·반응 | 멤버 | ✅ 전부 따로, 그룹 전체·멤버별, 양쪽 검사 | `send_*`, `embed_links`, `send_reactions` |
| `UserRestrictionsInviteUsers`, `UserRestrictionsPinMessages`, `UserRestrictionsEditTags`, `UserRestrictionsChangeInfo`, `CreateTopicsPermission` | 멤버 | ✅ (멤버가 정보 바꾸기·내 태그는 커밋 규칙으로 허용) | |
| `UserRestrictionsDuration`: Forever·1일·1주·1달·Custom | 멤버 | ✅ (직접 입력은 일 단위) | `exceptions.u` |
| `UserRestrictionsBlock` "Ban and remove from group" | 멤버 | ✅ | `ban` |
| 봇 추가 `AddBotButtonAsAdmin`/`AsMember` | 봇 | 🟡 멤버로 추가 | `AdminCard` |

## 34. 멤버·관리자·권한·내보낸 사람 `ChatUsersActivity`
| 화면 / 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 권한 화면 `ChannelPermissionsHeader` + Send Messages, Send Media(하위 10개, `ChatUsersActivity.java:411-421` 순서), Add Users, Pin, Edit Tags, Change Info, Create topics | ✅ 같은 화면·순서, MLS 설정 `member_deny` | `MemberPermissionsPage` |
| `Slowmode` 7단계 + 설명 | ✅ (ban_users 권한) | |
| `GroupNotRestrictBoosters`, `GroupMessagesChargePrice` | 💰 | |
| `ChannelBlacklist` "Removed Users" 행 → 화면 | ✅ | `BannedPage` |
| 예외 `ChannelAddException` "Add Exception" + 예외 목록(무엇이 막혔는지·남은 시간) | ✅ | `pick:restrict` → `MemberRestrictPage` |
| 관리자 목록 + `ChannelAddAdmin` + `MegaAdminsInfo` + 지정한 사람 `EditAdminPromotedBy` | ✅ | `AdminsListPage` |
| `ChannelAntiSpam` | ⛔ 서버가 내용 모름 | |
| `ChannelHideMembers` + `ChannelHideMembersInfo` | ✅ 멤버 화면 위(기준 위치), 앱 표시 규칙 | `MembersListPage` |
| `ChannelMemberTags` "Allow Member Tags" | 🟡 역할(`chat.roles`) 켬/끔으로 | |
| `ChannelSignMessages` / `ChannelSignMessagesWithProfile` | 🟡 서명만(프로필 표시 🔴) | |
| `BroadcastGroupConvert` → 39장 | ✅ (기준은 한도 근처에서만 보임 — 우리는 늘 맨 아래 따로) | |
| 멤버 목록: 검색 `SearchMembers`, `GroupContacts`/`ChannelBots`/`ChannelOtherMembers` 섹션, 직함 표시, 누르면 멤버 대화상자 | ✅ | `MembersListPage`, `MemberDialog` |
| `AddMember`/`AddSubscriber`, `ChannelInviteViaLink` | ✅ | |
| `EventLog` | ✅ | |

## 35. 초대 링크 `ManageLinksActivity` + `LinkEditActivity` + `InviteLinkBottomSheet`
링크는 만든 기기에만 있음(서버는 해시만 앎). 화면 `GroupPages.kt`, 엔진 `invites.rs`.

| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 기본 링크 `ChannelInviteLinkTitle` + 복사·공유·QR(`GetQRCode`, `QRCodeLinkHelpGroup`)·취소(`RevokeAlert` → `RevokeAlertNewLink`) + `PrimaryLinkHelp` | ✅ 단 "영구" ⛔ — 서버가 링크를 30일까지만 지킴(만료되면 새로 만듦) | `PrimaryLinkBox`, `primary_invite_link` |
| `CreateNewLink` → `LinkEditActivity`: `ApproveNewMembers2`(링크별 승인), `LimitByPeriod`(1시간·1일·1주·제한 없음·직접, `LinkEditActivity.java:117`), `LimitNumberOfUses`(1·10·100·제한 없음·직접, 승인 켜면 숨김), `LinkNameHint`/`LinkNameHelp`, `CreateLink`/`SaveLink`, `RevokeLink` | ✅ 편집은 한도를 줄이기만(서버가 처음 정한 한도가 바깥) / `RequireMonthlyFee` 💰 | `LinkEditPage`, `edit_invite_link` |
| 링크 목록(이름, `PeopleJoined`, `CanJoin`, `JoinRequests`, 남은 시간/만료) | ✅ | `InviteLinksPage` |
| `LinksCreatedByOtherAdmins`, `PermanentLinkForThisAdmin` | ⛔ 다른 관리자 링크는 그 기기에만 있음(서버가 링크 내용을 모르게 한 설계) | |
| `RevokedLinks` + `DeleteAllRevokedLinks` (+ `DeleteAllRevokedLinkHelp`) | ✅ | `delete_revoked_links` |
| 링크 시트: 링크·복사·QR, 들어온 사람 목록, 요청 수, `LinkCreatedeBy`, 편집 | ✅ (들어온 사람 최근 100명) | `LinkSheetPage` |

## 36. 관리 기록 `ChannelAdminLogActivity` + `AdminLogFilterAlert2`
| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 기록 목록(바뀐 것, 지운 메시지 id, 시각) | 🟡 글 줄 목록(말풍선 모양·전/후 비교 🔴) | `GroupAdminScreen("log")` |
| 빈 화면 `EventLogEmpty2` | ✅ | |
| 검색 `Search` | ✅ | `GroupAdmin.kt` logQuery |
| 정보 `EventLogInfoTitle` | 🟡 설명 Caption(이 기기가 본 것만 — 기록은 기기마다) | `admin_log_note` |
| 거르기 `EventLogFilterByActions`: 섹션 Members And Admins(New Admin Rights, New exceptions, New members, Members left, Members Tag Updates), Group Settings(Group info, Invite links, Voice chats), Messages(Deleted, Edited, Pinned) — 섹션 전체 체크 + 하위, `AdminLogFilterAlert2.java:223-261` 순서 | ✅ (음성 채팅은 통화 없음 — 항목만) | `LOG_SECTIONS` |
| `EventLogFilterByAdmins` + `EventLogFilterByAdminsAll`, `EventLogFilterApply` | ✅ | |
| 새로 기록되는 것: 관리자 권한·직함, 멤버 권한, 예외, 모양, 게시물 수정, 링크 편집·취소, 주제 고정·숨김·삭제 | ✅ | `admin_log.rs` |
| 기록 메시지 길게: `Copy`, `Restrict`, `Ban`, `ReportFalsePositive` | 🔴 | |

## 37. 반응 설정 `ChatReactionsEditActivity` (+ `ChatCustomReactionsEditActivity`)
| `AvailableReactions` 머리: `AllReactions` "All reactions" / `SomeReactions` "Some reactions" / `NoReactions` "No reactions" + 설명 `EnableAllReactionsInfo` 등, `OnlyAllowThisReactions` 격자(커스텀 이모지 포함, 부스트 수준) | ✅ 모두/일부(최대 100, 보낼 때·받을 때 검사)/없음 |
|---|---|

## 38. 가입 요청 `MemberRequestsActivity`
| 요청 목록(사진·이름·시각·소개), `Add to group`/`Dismiss`, 검색, 모두 처리 | 🟡 계정 ID 앞자리·시각 + 수락/거절, 링크별 요청 수 ✅ | `JoinRequestsCard` |
|---|---|---|

## 39. 일반 그룹 → 슈퍼그룹 → 방송 그룹
우리 그룹은 한 종류(MLS 그룹)라 "올리기"로 바뀌는 것은 없음 — 기준 앱의 줄·안내만 같은 시점에 보임.

| 단계 (키 = English) | 우리 상태 |
|---|---|
| 일반 그룹 최대 `maxGroupCount`=200 (`MessagesController.java:1583`); 만들 때 200명 넘게 고르면 `SoftUserLimitAlert` | ✅ 새 그룹 1단계에서 200명에서 멈추고 알림 (`GroupCreate.kt`) |
| 200명(계정) 넘으면 줄 `ActionMigrateFromGroup` "This group was upgraded to a supergroup" | ✅ 기기마다 한 번, 대화에 서비스 줄 (`admin_log.rs` `note_supergroup`, 종류 `migrated`) — 201명 실제 테스트는 안 함 |
| 슈퍼그룹 `maxMegagroupCount` 10,000 | 🟡 한도 없음(실측 2,000 기기) — 한도 닿음 `GigagroupAlertTitle` 알림 🔴 |
| `BroadcastGroupConvert` 안내 `GigagroupConvertTitle` + `GigagroupConvertInfo1..3` + `GigagroupConvertProcessButton`/`GigagroupConvertCancelButton` → `GigagroupConvertAlertTitle`/`…AlertText` → 완료 알림 | ✅ (`BroadcastConvertPage`, 되돌릴 수 없음은 모든 기기가 검사) |
| 방송 그룹 표시 `BroadcastGroup`, `BroadcastGroupInfo` | ✅ 편집 화면 종류 값·권한 화면·전환 알림 |

## 40. 그룹·채널 모양 `ChannelColorActivity` / `GroupColorActivity`
| 항목 | 우리 상태 |
|---|---|
| 그룹: 프로필 미리보기, 프로필 색, `ChannelProfileLogo`, `ChannelProfileColorReset`, `GroupProfileInfo`, `GroupEmojiStatus` + 설명 (`GroupColorActivity.java:69-107` 순서) | ✅ (색은 우리 이름 색 7개 — 기준 프로필 색 16개 중 나머지 🔴) |
| 채널: 메시지 미리보기, 답장 색, `ChannelReplyLogo`, 프로필 색·로고, `ChannelEmojiStatus` (`ChannelColorActivity.java:1016` 순서) | ✅ |
| `GroupEmojiPack`, `GroupStickerPack`, `ChannelWallpaper`/`GroupWallpaper` | 🔴 |
| 부스트 수준 잠금 `BoostingGroupBoostWhatAreBoosts` | ⛔ 부스트는 유료(💰) — 잠그지 않고 모두에게 열어 둠 |
| 모양 값은 MLS 설정 `look`, change_info 권한, 모든 기기 검사 | ✅ `rights.rs` `set_group_look` |

## 41. 주제 `TopicsFragment` / `TopicCreateFragment`
| 항목 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 주제 목록 화면(아이콘·이름·마지막 글·안 읽음·닫힘·고정), `NoTopics` + `NoTopicsDescription` | ✅ | `GroupPages.kt` `TopicsPage` |
| 메뉴 `CreateTopic`, `TopicViewAsMessages` | ✅ / `AddMember`, `ReportChat`, `LeaveMegaMenu` 🔴(정보 화면에 있음) | |
| 주제 길게: `DialogPin`/`DialogUnpin`(최대 3, `topicsPinnedLimit`), `MarkAsRead`, `CloseTopic`/`RestartTopic`, 편집, `DeleteTopics`(+ `DeleteSelectedTopic`), General `Hide`/`Show` | ✅ 모두에게(받는 기기 검사) / `Mute` 🔴 | `topics.rs` `pin_topic`, `delete_topic`, `hide_general_topic` |
| 만들기 `NewTopic`/`EditTopic`: `CreateTopicTitle`, `EnterTopicName`, 색 거품 6색(`ForumBubbleDrawable.java:42`, 누르면 다음 색) 또는 이모지 아이콘, General 숨기기 `EditTopicHide` | ✅ (아이콘은 일반 이모지 — 커스텀 이모지 🔴) | `TopicEditPage` |
| 주제 만든 사람도 이름·아이콘·닫기 가능(`canManageTopic`) | ✅ | |
| 대화방 주제 칩 줄 + 목록 열기 | ✅ | `TopicBar` |
| 검색 `Topics`/`SearchMessages` | 🔴 | |

---

## 42. 연락처 탭 `ContactsActivity` (+ `ContactsAdapter`, `ContactAddActivity`, `NewContactBottomSheet`)
| 항목 (키 = English) | 타일 | 우리 상태 | 우리 위치 |
|---|---|---|---|
| 제목 `Contacts`, 검색 `SearchContacts`, 정렬 단추 `AccDescrContactSorting` (`SortedByName`/`SortedByLastSeen`) | | ✅ 정렬 단추(다른 순서 아이콘), 기본 마지막 접속 순(SharedConfig.sortContactsByName=false), 기기에 저장 / 이름순 글자 구역 🔴 | `ContactsSort.kt`, `ContactsScreen` |
| `InviteFriends` "Invite Friends" | 1CA5ED→1488E1 | 🔴 | |
| `RecentCalls` "Recent calls" | 55CA47→27B434 | ✅ | `ContactsScreen` |
| (새 메시지 고르기에선) `NewGroup` "New Group", `NewChannel` "New Channel", `NewSecretChat` | | 🟡 FAB 메뉴로 | `ChatListScreen` |
| 스토리 줄(연락처 위) + 길게 `NotificationsStoryMute`, `ShowInChats`, `Hide` | | 🔴 | |
| 연락처 행(사진 46~50dp, 이름, 접속 상태) | | ✅ 이름·확인 배지·접속 상태(1:1 대화의 last seen, 온라인은 파랑) | `ContactsScreen` |
| 연락처 길게: `SendMessage`, `OpenProfile`, 여러 개 `Delete` (`DeleteContactTitle`) | | 🔴 | |
| 새 연락처 단추(FAB) → `NewContact`: `FirstName`, `LastName`, 전화, `AddNotes` | | ⛔ 전화 대신 QR·아이디 | `SettingsRow` "QR로 친구 추가", "아이디로 찾기" |
| 연락처 편집 `EditContact`: 이름 바꾸기, `SuggestUserPhoto`, `UserSetPhoto`, `ResetToOriginalPhoto`, `UserSuggestBirthday` | | 🔴 | |
| `SearchPeopleByUsername` 전체 검색 | | ✅ 아이디로 찾기 | `FindByName` |
| (우리만) 차단한 사람 섹션 + 차단 해제 | | ✅ | `ContactsScreen` |

## 43. 통화 탭 `CallLogActivity` (+ `VoIPFragment`, `GroupCallActivity`, `CreateGroupCallSheet`)
설계: `docs/PROTOCOL.md` 8.18 (신호는 MLS 메시지, 미디어는 WebRTC DTLS-SRTP 위 SFrame, 키는 MLS exporter, 서버·중계는 키를 모름), `docs/THREAT_MODEL.md` "Calls".
| 항목 | 우리 상태 | 우리 위치 |
|---|---|---|
| 빈 화면 `MakeYourFirstCall` "Make your first call", `MakeYourFirstCallHint` | ✅ (그림 110dp 자리는 Material 아이콘, 숫자는 우리 메시 한도 8 — 기준 100) | `CallLogScreen` |
| `GroupCallCreate2` "Create New Call" → 통화 링크(`GroupCallCreatedLinkTitle/Text/Copy`, `GetQRCode`, `GroupCallCreatedLinkJoinOr`, `GroupCallCreatedLinkJoinText` "Open Call >") | ✅ 링크 = 대화 초대 링크(`tree://call/…`), 들어오면 MLS 그룹에 먼저 들어간 뒤 통화 참여. 공유(`GroupCallCreatedLinkShare`)는 복사로 대신 | `CallLinkSheet`, `create_call_link` |
| `GroupCallShowInMainTabs`/`HideCallTab`, `TapToHideCallsTab` | ✅ (기기에 저장, 힌트는 처음 한 번) | `Calls.setShowTab`, `CallLogScreen` |
| 통화 목록(들어옴·나감·놓침 빨강, 같은 사람·같은 종류 묶음 "(n)", 시간, 오른쪽 다시 걸기), 길게 선택 `Delete`, `DeleteAllCalls`, `DeleteCallsForEveryone` | ✅ | `call_log`, `delete_calls`(+`forget`) |
| 1:1 통화 화면: 그라데이션(파랑·보라 → 연결되면 초록, 실패 주황), 뒤로, 이모지 4개(25dp), 사진 135dp, 이름 28, 상태(요청·기다림·벨·키 교환·연결·시간·다시 연결·통화 중·실패·종료), 받기/거절(60dp), 스피커·영상·음소거·종료(52dp, 글자 11) | ✅ (움직이는 물결·눈 효과 없음) | `VoipScreen` |
| 암호 이모지 4개: 누르면 크게 + `VoipCallEncryptionEndToEnd` + `CallEmojiKeyTooltip` + `VoipHideEmoji` | ✅ (MLS exporter → 기준 `emojifyForCall` 333개 목록) | `EmojiKeyPanel`, `calls.rs` `emojify` |
| 상대 마이크 꺼짐 `VoipUserMicrophoneIsOff`, 거절됨 `CallNotAvailable`, 받은 영상 전체 화면 + 내 영상 작은 창 | ✅ | |
| 화면 공유(1:1) `VoipVideoScreenSharing` | 🟡 그룹 화면에만 단추, PC만 | |
| 통화 후 평가 `VoipRateCallTitle` 별 5개 | ✅ 기기에만 저장(기준 앱은 자기 서버로 보냄 — 우리는 안 보냄) | `RateCall`, `rate_call` |
| 그룹 통화: 어두운 화면(voipgroup 색), 참가자(46dp, 말하는 중 초록·듣는 중 파랑·나·손 든 사람), 멤버 초대, 카메라·화면 공유·큰 음소거 단추(음소거 해제/말하는 중/음소거됨/기다리는 중)·나가기(+ 끝내기), 관리자 음소거·말하기 허용, 손들기, `ConferenceEncrypted` 이모지, 메뉴(새 참가자 음소거, 녹음, 초대 링크, 끝내기) | ✅ 중계 서버(SFU) 있으면 1000명, 없으면 메시 8명 | `GroupCallScreen`, `crates/tree-sfu` |
| 녹음 `VoipGroupRecordCall`/`VoipGroupRecording`, 라이브(채널 음성 채팅, 새 참가자 음소거 `VoipGroupOnlyAdminsCanSpeak`) | ✅ 녹음은 녹음하는 사람 기기에만 WAV(서버 안 거침), 라이브는 채널 관리자가 시작 / 영상 녹화·예약 음성 채팅 🔴 | `set_call_recording`, `set_call_muted_new` |
| 통화 서비스 메시지(통화 줄, "음성 채팅을 시작/끝냈습니다 (시간)") | ✅ | `CallLineView`, `groupCallLine` |
| 엔진 테스트: 울림·받기·거절·통화 중·부재중·끊기·다른 기기에서 받음·그룹(3명)·키(epoch마다 바뀜)·서버가 SDP를 못 봄·TURN 자격·중계·녹음 표시·라이브·통화 링크·평가 | ✅ `cargo test -p tree-client --test calls` (7) | |
| 미디어: 같은 기계 두 피어 실제 연결(ICE·DTLS-SRTP)·SFrame 오디오·H.264 영상·다른 키는 못 들음·녹음 파일, 중계 서버로 3명 오디오·영상 | ✅ `cargo test -p tree-call` (4+4), `tree-sfu` (1), `tree-client --test calls` 중계 끝까지(서버 토큰 → 중계 HTTP → 연결) | |
| 안드로이드 마이크·스피커(AudioRecord VOICE_COMMUNICATION + 에코 제거), 카메라(Camera2 → RGBA, 전면/후면 전환) | 🟡 코드만(SDK 없어 미빌드) | `AndroidCallDevices.kt` |
| PC 카메라 | 🟡 JDK에 카메라 API 없음 → 시험 무늬 카메라 | `DesktopCallDevices.kt` |

## 44. 새 그룹·새 채널 만들기
| 단계 (키 = English) | 우리 상태 | 우리 위치 |
|---|---|---|
| 그룹 1: `GroupCreateActivity` 제목 `NewGroup`, `SendMessageTo` "Add people..."(이름 칩), 연락처 목록 체크, `GlobalSearch`(@아이디), `MembersCountZero` "up to 200", `Next` | ✅ | `GroupCreate.kt` `GroupCreateFlow` |
| 그룹 2: `GroupCreateFinalActivity` 사진 `ChoosePhoto`, `EnterGroupNamePlaceholder`, `AutoDeleteMessages`(끔·1일·1주·1달) + `GroupCreateAutodeleteDescription`, `ChannelTopics` + `ForumToggleDescription`, 고른 멤버 목록, `Done` | ✅ | |
| `AddMembersForwardMessages` | 🟡 `chat.history_share` | |
| 채널 1: `ChannelCreateActivity` 사진, `EnterChannelName`, `DescriptionPlaceholder` + `DescriptionInfo` | ✅ | `ChannelCreateFlow` |
| 채널 2: `ChannelSettingsTitle` → `ChannelTypeHeader` 비공개/공개 + `ChannelInviteLinkTitle` + `ChannelPrivateLinkHelp` | ✅ 공개는 ⛔(32장 이유) | |
| 채널 3: `ChannelAddSubscribers` (`AddMutual`) | ✅ | |
| 새 방송 목록 `NewBroadcastList` | 🔴 | |

## 45. 스토리 `Stories/*`
끝단 암호화 설계: `docs/PROTOCOL.md` 8.17, 메시지 형식 `docs/APP_PROTOCOL.md` 12. 엔진 `crates/tree-client/src/stories.rs`(테스트 `tests/stories.rs` 3개), 서버 만료·삭제 토큰 `crates/tree-server/src/attachments.rs` + `migrations/0026_attachment_expiry.sql`(테스트 `tests/attachment_expiry.rs`), FFI `crates/tree-ffi/src/stories.rs`, 모델 `apps/shared/.../Stories.kt`, 화면 `apps/ui/.../StoriesUi.kt`, PC 테스트·스크린샷 `StoriesTest`(stories-01~10 낮/밤).

| 화면 / 항목 (키 = English) | 우리 상태 |
|---|---|
| 목록 위 스토리 줄 `DialogStoriesCell` (85dp, 칸 70dp, 사진 48dp, 이름 11sp/"My Story" 10sp, 고리: 안 봄 그라데이션 `stories_circle_dialog1/2` / 봄 회색 1.3dp / 친한 친구 초록 `closeFriends1/2`, 내 것 없으면 + 원) | ✅ `StoriesRow`, `StoryAvatar` (ThemeColors.java:873-876, night.attheme:532-535, DialogStoriesCell.java:112-142,1913-1922, StoriesUtilities.java:251,620,771). 길게 누르기 메뉴(메시지·프로필·알림 끄기·`ArchivePeerStories` 숨기기 / 내 것: `AddStory`·`SavedStories`·`ArchivedStories`) ✅. 숨긴 사람은 보관함 화면 줄에 ✅. 스크롤 시 제목 옆으로 접히는 애니메이션 🟡(줄이 목록과 함께 그대로 위에 있음) |
| 보기 `StoryViewer`/`PeerStoriesView`: 진행 막대(5dp·간격 2dp·높이 2dp), 사진 10초, 눌러 넘기기(왼쪽 1/3 뒤로), 길게 멈춤, 옆으로 밀어 다음 사람, 아래로 밀어 닫기, 답장 `ReplyPrivately` "Reply privately...", 반응(하트 `StoriesLikeButton` + 길게 반응 목록, `ReactionSent`), 메뉴 `Mute`, `ArchivePeerStories` "Hide Stories", `SaveToGallery`(프리미엄·허용된 것만), `StealthModeButton` "Hide My View", 신고, 채널은 `StoryReplyDisabled` | ✅ `StoryViewerScreen` (StoryLinesDrawable.java:78-161, PeerStoriesView.java:227,1275,1308,1332,6657-6685). 동영상 스토리 재생 🟡(PC에 동영상 재생기 없음: 아이콘만, 안드로이드도 아직), `CopyLink`/`BotShare`(공개 링크 없음, 기준 소스에 있으나 우리 서버에 공개 스토리 없음) 🟡, `TranslateMessage` 🔴(번역 기능 자체 없음), `StoryQualityIncrease` ✅(원본 그대로 보냄) |
| 내 것: `EditStory`(설명), 공개 범위 바꾸기, `SaveToProfile`/`ArchiveStory`, 삭제 `DeleteStoryTitle`, 본 사람 목록 `SelfStoryViewsPage`(반응 표시, `NobodyViews`, 만료 24시간 뒤 `ExpiredViewsStub`, 프리미엄은 계속) | ✅ (보는 사람 정렬 `StoryViewsSortDescription`·검색 🟡) |
| 올리기 `StoryRecorder`: 갤러리 / 카메라(안드로이드 시스템 카메라 `TakePicturePreview`, PC는 카메라 없음), 9:16 편집 화면, 그리기(기준 색 9개 PersistColorPalette.java:17-25)·글·돌리기·되돌리기, 캡션 `AddCaption`(200자, 프리미엄 2048), 기간 `StoryPeriodHint` 6/12/24/48시간(24시간 외 프리미엄, `StoryPeriodPremium`), `StoryUploading` | ✅ `StoryEditorScreen` (CaptionStory.java:63,116-122). 안드로이드 카메라 코드는 SDK 없어 컴파일 확인 못 함. 영상 녹화·라이브·이중 카메라·콜라주·음악·스티커/위치/링크/날씨/반응 위젯 🟡(기준 그림·애니메이션은 못 가져옴, 위젯 자리는 다음 단계) |
| 공개 범위 `StoryPrivacyBottomSheet`: `StoryPrivacyOptionEveryone`/`Contacts`(+"exclude people"/`StoryPrivacyOptionExcludePeople`), `CloseFriends`/`SelectedContacts`("edit list"/`StoryPrivacyOptionPeople`), 제외 `StoryPrivacyAlertExcludedContactsTitle`, 친한 친구 `StoryPrivacyButtonSaveCloseFriends` "Save List", `StoryPrivacyAlertBlocklistTitle` "Hide my stories from"(`StoryBlockList`), `StoryAllowScreenshots`, `StoryKeep` "Keep on My Page"(`StoryKeepInfo`/`StoryEnableKeep`), `StoryPrivacyButtonPost` "Post Story", 수정 `StoryPrivacyAlertEditTitle` + "Save Settings" | ✅ `StoryPrivacySheet` — 끝단 암호화로 허용된 1:1 대화에만 키가 감(서버·제외된 사람은 못 엶, 테스트로 확인) |
| 앨범 `StoriesAlbum` | 🟡 엔진·전송·"Posts" 앨범 칩 ✅, 앨범 만들기 화면 없음(엔진 `albums` 인자로만) |
| 프로필의 스토리: `ProfileStories` "Posts", `ProfileActionsAddStory`, `ProfileArchivedStories`/`ArchivedStories`("Only you can see archived stories…"), `NoPublicStoriesTitle2`, `NoArchivedStoriesTitle`, `StoriesAddPost` | ✅ `ProfileStoriesCard`, `StoryGridScreen` (내 프로필·상대 1:1 정보·채널 정보) |
| 스텔스 모드 `StealthModeAlert`: 지난 5분 보기 취소·앞으로 25분 안 보냄·1시간 대기(`stories_stealth_*`), `StealthModeOn`, 프리미엄만 | ✅ (MessagesController.java:1691-1699) |
| 채널 스토리 (`ChannelManageStories`: `EditAdminPostStories`/`EditStories`/`DeleteStories`) | ✅ 엔진 권한 비트 `post_stories`·`edit_stories`·`delete_stories`(group_rights.rs), 관리자 권한 화면 세 줄(`GroupRights.kt`, 기준은 "Manage Stories" 접는 묶음 — 우리는 펼친 세 줄), 채널 정보 "스토리 추가", 본 것·반응은 올린 관리자 기기에만 |
| 알림 `NotificationStory` "%s shared a story with you", 사람별 알림 끄기 | ✅ (알림 설정의 "Stories" 행은 11장 그대로 🟡 저장만) |
| 한도 `storyExpiringLimit` 50/100, 주 7/70, 월 30/300 | ✅ 엔진 (`STORIES_TOO_MUCH`) |

---|---|
| 목록 위 스토리 줄 `DialogStoriesCell` (내 것 + 연락처, 고리 색: 안 봄 그라데이션 / 봄 회색 / 친한 친구 초록) | 🔴 |
| 보기 `StoryViewer`/`PeerStoriesView`: 진행 막대, 눌러 넘기기, 길게 멈춤, 답장 `ReplyPrivately` "Reply privately...", 반응(하트 `StoriesLikeButton`), 메뉴 `Mute`, `ArchivePeerStories` "Hide Stories", `SaveToGallery`, `CopyLink`, `BotShare`, `TranslateMessage`, `ReportChat`, `StealthModeButton` "Hide My View", `StoryQualityIncrease`, 내 것: `EditStory`, `ViewStatistics`, 본 사람 목록 `SelfStoryViewsPage` | 🔴 |
| 올리기 `StoryRecorder`: 사진/영상/라이브, 이중 카메라, 콜라주, 그리기·글·스티커·위치·링크·날씨·반응 위젯, 음악, 캡션 `AddCaption`, 기간 `StoryPeriodHint`(6/12/24/48시간, `StoryPeriodKeep`) | 🔴 |
| 공개 범위 `StoryPrivacyBottomSheet`: `StoryPrivacyOptionEveryone`, `StoryPrivacyOptionContacts`, `StoryPrivacyOptionCloseFriends`, `StoryPrivacyOptionSelectedContacts`, 제외 `StoryPrivacyAlertExcludedContactsTitle`, `StoryAllowScreenshots` "Allow Screenshots", `StoryKeep` "Keep on My Page", 앨범 `StoriesAlbum`, `StoryPrivacyButtonPost` "Post Story" | 🔴 (설계: 끝단 암호화, 연락처에만 — PARITY.md 7장) |
| 프로필의 스토리 탭·하이라이트·보관함 | 🔴 |

---

## 46. 이모지·움직이는 이모지·커스텀 이모지·스티커·GIF — 기준 앱은 어떻게 하나

| 영역 | 기준 앱 동작(코드) | 자료가 어디서 오나 / 우리가 가져다 쓸 수 있나 | 우리 지금 |
|---|---|---|---|
| 기본 이모지 그림 | 시스템 글꼴이 아니라 앱 안 그림으로 그림(`messenger/Emoji.java` `loadBitmap(path)` → `assets/emoji.pack`, `EmojiPack.java`). 8묶음(`EmojiData`), 국기 포함 | **기준 앱 소유 그림(애플 스타일 이모지 이미지 묶음, 저작권 불분명)** → ⛔ 복사 금지. 우리는 OFL/Apache 이모지 글꼴(예: Noto Color Emoji) 또는 시스템 글꼴 | 🟡 시스템 글꼴로 글자 그대로(`Emoji.kt`) |
| 최근 이모지 | 사용 횟수 기록 `emojiUseHistory`, 최대 48개, 자주 쓴 순 | 코드 동작(우리 식으로 새로 씀) | 🟡 최근 24개, 쓴 순서(`Look.recentEmoji`, `MAX_RECENT=24`) |
| 피부색 | 길게 누르면 5색 고르기 창 `EmojiColorPickerWindow`, 고른 색 기억 `Emoji.emojiColor`, 두 사람 이모지는 `CompoundEmoji.skinTones` 두 개, `EmojiData.emojiColoredMap` | 유니코드 규칙(누구나 씀) | 🔴 |
| 이모지 검색 | 키워드 사전(서버 `getEmojiKeywords`, 언어별) + `SuggestEmojiView` | 키워드 자료는 서버 것 ⛔; 공개 CLDR 주석(유니코드, 무료)으로 대신 가능 | 🔴 |
| 움직이는 이모지(한 개만 보내면 움직임) | 서버 스티커 묶음 `AnimatedEmojies`(`inputStickerSetAnimatedEmoji`), `.tgs`(Lottie) 파일, 누르면 효과 `EmojiAnimationsOverlay` | **서버 소유 그림** ⛔. Lottie 형식 자체는 열린 형식(MIT 라이브러리) → 우리 그림을 우리가 만들면 가능 | 🔴 |
| 커스텀 이모지 | 문서 ID로 가리키는 스티커(`AnimatedEmojiSpan`/`AnimatedEmojiDrawable`), 이모지 팩(`TYPE_EMOJIPACKS`), 프리미엄만 보내기, 이모지 상태·답장 무늬·반응에도 씀 | 팩은 사용자가 만든 서버 자료 ⛔. 코드 방식만 참고 | 🟡 엔진: 이모지 팩 만들기·설치, 반응에 커스텀 이모지(`custom_emoji_of`, `react_sticker`) / 글 안에 넣기·보이기 🔴 |
| 스티커 팩 | 서버 묶음(설치·보관·순서·추천 `getFeaturedStickers`), 형식 webp / tgs(Lottie) / webm(영상), 팩 시트 `StickersAlert`, 만들기는 @stickers 봇 + 앱 안 만들기(`StickerMakerView`, 배경 지우기) | 팩 그림은 각 작가·서버 것 ⛔ | 🟡 정원사로 만들기·링크로 설치, 패널 탭(`StickerPanel`, `rich_media.rs` `create_sticker_pack`) |
| 즐겨찾기 스티커 | `stickersFavedLimitDefault`=5 (프리미엄 200) | — | 🔴 |
| 최근 스티커 | 최근 20개 + 지우기 | — | 🔴 |
| 추천(트렌딩) | 서버 목록 | 서버 자료 ⛔ (우리 서버가 우리 목록을 주면 가능) | 🔴 |
| 마스크 | 사진 편집기에서 얼굴에 붙이기(`TYPE_MASK`, `PhotoFace`) | 서버 자료 ⛔ | 🔴 |
| 스티커 추천(이모지 치면) | `SuggestStickers` 전체/설치한 것/끔 | — | 🔴 |
| GIF 검색 | 인라인 봇 `gifSearchBot`="gif" (서버가 외부 GIF 서비스 중계), 분류 이모지 칩 `gifSearchEmojies`, 추천 `FeaturedGifs` | 외부 서비스 약관 따름 | 🟡 우리 서버 중계 `server.gif_relay` + 검색(`GifTab`, `gif_search`) |
| 저장한 GIF | `savedGifsLimitDefault`=200(400), 메시지 메뉴 `SaveToGIFs` | — | 🔴 |
| 반응 이모지 | 서버 `getAvailableReactions`(움직이는 효과 포함), 기본 top reactions, 두 번 누르기 빠른 반응 | 그림은 서버 것 ⛔ | 🟡 글자 이모지 반응 |

### 46.1 기준 앱 자료(assets·res) — 무엇을 쓰고 무엇을 안 쓰나
| 자료 | 위치 | 판단 |
|---|---|---|
| 이모지 그림 묶음 | `assets/emoji.pack`, `assets/emoji/` | ⛔ 쓰지 않음(제3자 그림) |
| Lottie 움직임 426개 (보관함, 폴더, 스티커 전환, 녹음 지우기, 다운로드, 암호 잠금, 설정 아이콘 등) | `res/raw/*` (예: `chats_archive`, `filters`, `passcode_lock`, `keyboard_to_sticker`, `msg_emoji_*`) | ⛔ 기준 앱 그림. GPL로 바꿔도 상표·그림 문제 남음 → 변호사 확인 필요. 우리 것 새로 만들기 |
| 아이콘 그림 약 1,000개 | `res/drawable-*dpi/` | ⛔ 같은 이유. Material Symbols(Apache 2.0)로 대체 중 ✅ |
| 테마 파일 `.attheme` (day, night, darkblue, arctic, bluebubbles) | `assets/` | 🟡 색 값은 사실이라 참고(우리 `Theme.kt`가 이미 참고), 파일은 복사 안 함 |
| 글꼴 | `assets/fonts/` (`rmedium.ttf` 등 Roboto=Apache 2.0, `rmono` Roboto Mono, `mw_*` 등) | 🟡 Roboto는 원본 배포처에서 따로 받아 쓸 수 있음. 우리는 Pretendard(OFL) 사용 ✅ |
| 국가·전화 자료 `countries.txt`, `PhoneFormats.dat` | `assets/` | ⛔ 필요 없음(전화 없음) |
| 셰이더·모델 `shaders/`, `models/` | `assets/` | ⛔ |
| 앱 아이콘 `mipmap-*` | `res/` | ⛔ 상표 |
| 문구 `strings.xml` | `res/values/` | 키 이름·뜻만 참고, 우리 한국어·영어 문구는 새로 씀 ✅ |

---

## 47. 우리에게만 있는 화면(기준 앱에 없음)
| 화면 | 위치 |
|---|---|
| 온보딩(계정 만들기, 기기 잠금 문장, 기기 연결 QR·6자리) | `Onboarding.kt` |
| 안전 번호(숫자·QR 비교) | `People.kt` `SafetyScreen` |
| 고스트 모드 | `Settings.kt` `GhostPage` |
| 공개 공간(서버 평문 채널·그룹, "공개" 배지) | `Spaces.kt` `PublicScreen`, `PublicSpaceScreen` |
| 정원사(봇·스티커 팩 만들기 대화) | `GardenerScreen.kt` |
| 고급: 모든 설정(기능 적용/해제) | `SettingsPage("advanced")` |
| 역할(색·권한 태그) | `GroupAdmin.kt` `GroupAdminScreen("roles")` |
| 일정(RSVP) | `MediaCompose.kt` `EventDialog`, `EventContent` |
| 나중에 알림 | `Organize.kt` `RemindDialog` |
| 사진 편집(그리기·글·흐림·자르기) | `PhotoEditor.kt` (기준 앱 `PhotoViewer` 편집기 대응, 필터·스티커·마스크 🔴) |

---

## 48. 집계

화면 수: 기준 앱 화면·시트 **95개**를 덮었다(1장 1개, 2장 1, 3장 5(로그아웃 포함), 4장 5, 5장 1, 6장 2, 7~9장 5, 10장 2, 11~13장 5,
14~19장 7, 20장 3, 21~22장 3, 23장 4, 24장 3, 25장 4, 26장 12, 27~30장 6, 31~41장 13, 42~44장 9, 45장 4).

상태 수(1~46장 표의 행마다 첫 번째 상태 표시로 셈, 47장 "우리만"과 46.1 자료표는 뺌. 2026-11-29):

| ✅ 있음 | 🟡 일부 | 🔴 없음 | ⛔ 다르게 | 💰 돈 | 합계 |
|---|---|---|---|---|---|
| 112 | 159 | 270 | 26 | 17 | 584 |

한 행에 여러 항목(키)이 묶인 곳이 많아서, 문구 키 단위로 세면 🔴 비율이 더 높다.

---

## 49. 빠진 것 우선순위 (높은 것부터)

기준: (1) 매일 쓰는 화면에서 바로 눈에 띄는 것, (2) 엔진은 있는데 화면만 없는 것(싸게 채움), (3) 서버·암호화 설계가 필요한 큰 것.
💰·⛔는 뺐다.

### 1순위 — 매일 쓰는 화면, 화면만 만들면 됨
1. 대화 목록 밀기 동작(보관·고정·읽음·알림·삭제·폴더) + 대화 설정의 밀기 고르기 (25.4, 4장)
2. 대화 여러 개 고르기 모드 + 액션바(고정·알림·보관·삭제·폴더·읽음·기록 지우기) (25.5)
3. 대화 삭제·기록 지우기(나만/상대도) 대화상자 + 되돌리기 막대 (25.5, 26.1)
4. 인용 답장(글 일부 고르기) + 답장 옵션 시트(다른 대화에 답장) (26.4, 26.6)
5. 메시지 메뉴: 나만 지우기, 사유 고르는 신고, 본 사람/읽은 시각 (26.4)
6. 이모지 피부색 고르기 + 국기 묶음 + 최근 48개·자주 쓴 순 (26.9, 46)
7. 스티커 패널: 최근·즐겨찾기 탭, 스티커 크게 미리보기, 패널 펼치기 (26.9)
8. GIF: 저장한 GIF(메시지 메뉴 "GIF에 저장"), 추천·분류 칩 (26.9, 46)
9. 커스텀 이모지를 글에 넣고 보이기(엔진 `emoji_pack` 있음) + 이모지 팩 관리 화면 (23, 46)
10. 스티커와 이모지 설정 화면(내 팩 목록·순서·보관, 이모지 크게, 스티커 추천, 빠른 반응 고르기) (23)
11. 첨부: 사진 격자(카메라 칸, 여러 장, 앨범으로 묶기, 원본으로 보내기, 가림, 고화질) + 캡션 (26.8)
12. 입력창: 글 고르고 서식 메뉴(밑줄·링크 포함), 18sp 글자, 채널 조용히 보내기 종, 접속하면 보내기 (26.7)
13. 이름(성·이름) 바꾸기 화면 — 지금 없음 (3장)
14. 소개(Bio)·생일 + 공개 범위 화면 (3, 5, 6장)
15. 공개 범위 공통 화면(모두/연락처/아무도 + 항상 허용/허용 안 함 예외)을 마지막 접속·사진·초대·전달·음성 메시지에 (6장)
16. 메시지 자동 삭제 기본값 화면 + 대화별 기간 고르기 팝업(1일·1주·1달·직접) (9장)
17. 대화 정보: 사람 프로필에 @아이디·소개·생일 행, 공유 미디어 탭 추가(음성·음악·GIF·공통 그룹), 미디어 달력 (27, 30장)
18. 폴더 탭: 안 읽음 수, 길게 메뉴(편집·모두 읽음·모두 알림 끄기·순서·삭제), 폴더 편집 화면(종류 포함·제외 규칙, 순서) (20, 25.2)
19. 검색: 대화·사람 섹션, 미디어·링크·파일·음악·음성 탭, 최근 검색, 대화 안 사람·날짜로 찾기 (25.7, 26.3)
20. 알림 설정 전체: 1:1·그룹·채널별(켬·미리보기·소리·진동·중요도), 예외, 앱 안 소리·진동, 배지 설정, 초기화 (11~13장)

### 2순위 — 그룹·채널 관리 (엔진 키는 대부분 있음)
21. 그룹·채널 편집 화면 한 곳으로(설명, 종류, 기록 공유, 서명, 반응, 권한, 관리자, 내보낸 사람, 삭제) (31장)
22. 권한 화면: 사진·영상·음악·파일·링크를 따로, 멤버별 예외, 느린 모드 시간 막대 (33, 34장)
23. 관리자 권한 세부(정보 바꾸기·관리자 추가·익명·남의 글 수정·직함) + 소유권 넘기기 화면 (33장)
24. 초대 링크 여러 개(이름·기간·횟수·링크별 승인·들어온 사람) (35장)
25. 관리 기록 거르기(종류·관리자)와 검색, 지운 메시지 보기 (36장)
26. 반응: 일부만 허용 고르기 (37장)
27. 그룹·채널 모두에게서 삭제 (31장)
28. 내보낸 사람 목록·멤버 숨기기·멤버 검색 (34장)
29. 슈퍼그룹 올리기 줄 + 방송 그룹 전환 흐름 (39장)
30. 새 그룹 2단계(사진·자동 삭제·주제) / 새 채널(사진·설명·구독자 추가) (44장)

### 3순위 — 보기·설정
31. 대화 설정: 말풍선 모서리, 대화 목록 두 줄/세 줄, 강조색·테마 목록, 밤 모드 예약 (4장)
32. 배경 고르기(갤러리·색·무늬) + 대화별 배경·테마 시트 (4.2)
33. 이름 색·프로필 색(기준 앱 이름 색 7종부터 — 지금은 아바타 색을 이름 색으로 씀) (4.3, 26.3)
34. 아바타 그라데이션(기준 앱은 위→아래 두 색, 우리 단색) (`Components.kt` `Avatar`)
35. 하단 탭 치수(56dp·여백 8·모서리 28)와 길게 누르기 메뉴, 프로필 탭에 내 사진 (1장)
36. 설정 첫 화면 큰 머리(90dp 사진·카메라 단추·22sp 이름) + 설정 검색 + 로그아웃 (2장)
37. 데이터와 저장공간: 저장공간 사용량(종류별 지우기, 보관 기간, 최대 크기), 자동 다운로드 종류·크기별, 갤러리 저장, 데이터 사용량 (14~18장)
38. 절전 화면 전체(배터리 기준 + 항목별) (21장)
39. 기기 화면: 기기 이름·앱·마지막 활동, 다른 기기 모두 해제, 오래 안 쓴 기기 자동 해제, 상세 시트 (10장)
40. 암호 잠금: 자동 잠금 시간, 목록 머리 자물쇠 (7장)
41. 연락처: 정렬, 접속 상태, 길게 메뉴, 연락처 이름 바꾸기·메모 (42장)
42. 보관함: 당겨 숨기기, 보관함 설정 화면 (25.6)
43. 주제 목록 화면·주제 아이콘·주제 메뉴 (41장)
44. 투표 세부(퀴즈·정답 설명·다시 투표·선택지 추가·섞기·결과 숨기기·기간) + 할 일 목록 + 연락처 보내기 + 음악 보내기 (26.8)
45. 동그란 영상 메시지 녹화(엔진 `send_video_note` 있음) + 녹음 고정·밀어서 취소·한 번 듣기 (26.7)

### 4순위 — 큰 설계가 필요한 것 (PARITY.md 넣는 순서와 같음)
46. 스토리 전체(줄·보기·올리기·공개 범위, 끝단 암호화) (45장)
47. 통화(1:1 → 그룹·라이브, 통화 탭) (43장)
48. 번역·음성→글자(기기 안에서만) (22, 26장)
49. 여러 계정 (1, 3장)
50. 패스키, 링크 미리보기 만들기(보내는 기기), 미니앱 (8, 26.6장)
