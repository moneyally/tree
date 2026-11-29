# 대화 목록(Chat list, 메인 탭) 명세 (CHATLIST_SPEC)

정원이 보여 준 AyuGram 안드로이드 스크린샷(밤 테마, 한국어)의 **대화 목록 화면**을
똑같이 만들 수 있도록, 치수·색·동작을 소스에서 읽어 적은 문서. 앱 코드는 쓰지 않았다.

- 근거 1 (기준 앱): 텔레그램 안드로이드 sparse clone, HEAD `21f7d109da6a` (2026-11-12 커밋).
- 근거 2 (AyuGram): `https://github.com/AyuGram/AyuGram4A` (GitHub 페이지에서 존재 확인, GPL-2.0, 공개 저장소).
  sparse clone HEAD `7013145676d3` (브랜치 `rewrite`, **2023-07-28 커밋, 앱 버전 9.6.6**, `gradle.properties:15`).
  - 공개 저장소에는 브랜치가 `rewrite` 하나뿐이고, 마지막 공개 커밋이 2023년이다. 스크린샷 속
    "유리 탭 바 + 검색 알약" 디자인은 텔레그램 12.4(2026-02) 디자인이라 **현재 AyuGram 소스는 공개돼 있지 않다**.
    그래서 AyuGram 부분은 "2023년 공개 소스 기준"이고, 현재 빌드의 변경은 확인 못 했다(아래 "확인 못 한 것").
  - 커뮤니티 포크 `apofeoziy/NotSoAndroidAyuGram`도 확인했는데 같은 9.6.6 기반(2024-11)이라 더 새 정보 없음.
- 2026-11-29에 읽음. 코드 복사 금지 규칙(CLAUDE.md 하드 룰 2): 값·문구 키만 참고, 코드는 새로 쓴다.
- **이름·로고 주의**: 스크린샷의 "AyuGram" 글자와 마스코트, 텔레그램 워드마크는 쓰지 않는다. 우리 자리에는 Secretgram 이름·로고(디자인 규칙 2).

### 줄 번호 약어

텔레그램 파일은 `.../ref/tg/TMessagesProj/src/main/` 아래, AyuGram 파일은 `.../ref/ayu/TMessagesProj/src/main/` 아래.
(`...` = `/tmp/claude-0/-home-user/205bb43a-6566-5410-a5e8-53fd5d1dbbaf/scratchpad`. 스크래치 폴더라 지워질 수 있음 → 커밋 해시로 다시 받기.)

| 약어 | 파일 |
|---|---|
| `DA` | `java/org/telegram/ui/DialogsActivity.java` |
| `DC` | `java/org/telegram/ui/Cells/DialogCell.java` |
| `DAd` | `java/org/telegram/ui/Adapters/DialogsAdapter.java` |
| `TH` | `java/org/telegram/ui/ActionBar/Theme.java` |
| `TC` | `java/org/telegram/ui/ActionBar/ThemeColors.java` (낮 기본색) |
| `DB` | `assets/darkblue.attheme` (밤 기본 테마 "Dark Blue") |
| `NI` | `assets/night.attheme` (밤 테마 "Night") |
| `AB` | `java/org/telegram/ui/ActionBar/ActionBar.java` |
| `SC` | `java/org/telegram/ui/Stories/DialogStoriesCell.java` |
| `SU` | `java/org/telegram/ui/Stories/StoriesUtilities.java` |
| `FSF` | `java/org/telegram/ui/Components/FragmentSearchField.java` |
| `MT` | `java/org/telegram/ui/MainTabsActivity.java` |
| `MTL` | `java/org/telegram/ui/MainTabsLayout.java` |
| `GTV` | `java/org/telegram/ui/Components/glass/GlassTabView.java` |
| `BBP` | `java/org/telegram/ui/Components/blur3/drawable/color/impl/BlurredBackgroundProviderImpl.java` |
| `FFB` | `java/org/telegram/ui/Components/FragmentFloatingButton.java` |
| `AVD` | `java/org/telegram/ui/Components/AvatarDrawable.java` |
| `BCP` | `java/org/telegram/ui/Components/BubbleCounterPath.java` |
| `STR` | `res/values/strings.xml` |
| `A:xxx` | AyuGram 저장소의 같은 파일 (예: `A:DC` = AyuGram의 DialogCell) |
| `AYP` | AyuGram `java/com/radolyn/ayugram/ui/preferences/AyuGramPreferencesActivity.java` |
| `AYC` | AyuGram `java/com/radolyn/ayugram/AyuConfig.java` |
| `AYX` | AyuGram `res/values/ayu.xml` (영어 문구) |
| `EXC` | AyuGram `java/com/exteragram/messenger/ExteraConfig.java` |

"굵게(bold)" = 텔레그램 `AndroidUtilities.bold()` = Roboto **Medium(500)** (우리 규칙: 굵은 글씨 전부 Medium).
색 표기: 낮 = `TC` 기본값, 밤 = `DB`(기본 밤 테마) / `NI`. 테마에 없는 키는 `TH`의 fallback 키 값을 쓴다.

---

## 0. 스크린샷 항목별 출처 (텔레그램 현재 디자인 vs AyuGram)

| 스크린샷에 보이는 것 | 출처 | 근거 |
|---|---|---|
| 왼쪽 위 겹친 스토리 동그라미(링) | 텔레그램 (스토리 줄이 접힌 상태) | `SC:142`, `SC:425-428`, `DA:5235` |
| 큰 제목 + 작은 그림 | 자리는 텔레그램(워드마크 로고 자리). 글자 "AyuGram"+마스코트는 **AyuGram (현재 빌드, 소스 없음)** | `DA:3439-3446`, `SC:336-343` |
| 오른쪽 위 ⋮ 만, 검색·QR 아이콘 없음 | 텔레그램 (검색칸이 보이면 검색 아이콘 숨김, 헤더에 QR 없음) | `DA:3141`, `DA:3365`, `DA:13702-13721`, `DA:13792-13800` |
| 가로 꽉 찬 둥근 검색칸 "대화 검색" | 텔레그램 | `DA:5255`, `FSF:279-280`, `STR:288` |
| 보관함(Archived Chats) 행, 회색 원 + 회색 숫자 | 텔레그램 | `DC:2244`, `AVD:661-664`, `DC:5350` |
| 행 사이 구분선 없음 | 텔레그램 현재 디자인 (예전 9.6은 있었음) | `DAd:1031` vs `A:DAd:790,795` |
| 고정 대화: 시간이 핀과 함께 어두운 둥근 칩 안 | 텔레그램 현재 디자인 | `DC:4205-4247` |
| 읽음 체크·강조색 보라 | 테마 강조색(accent). **AyuGram 기본값 아님** (아래 6장) | `TH:4013`, `A:TH:4367` |
| 이름 뒤 음소거 아이콘 | 텔레그램 | `DC:4506-4516`, `TH:8050` |
| 떠 있는 좁은 유리 탭 바, 탭 4개, 선택 탭 둥근 강조 | 텔레그램 12.x | `MT:326-334`, `MTL:59-144`, `GTV:152-160` |
| 대화 탭 숫자 배지 36 | 텔레그램 (전체 안 읽은 수) | `MT:423-428`, `GTV:178-212` |
| 프로필 탭 = 내 사진 | 텔레그램 | `GTV:431-449` |
| 연필(FAB) 안 보임 | 텔레그램은 기본으로 보이고 아래로 스크롤하면 숨김. 스크린샷은 숨긴 상태로 보임. AyuGram이 없앴는지는 **확인 못 함** | `DA:4651-4683`, `DA:4455-4466`, `DA:8783-8792` |

---

## 1. 화면 구조 (위→아래)

1. 상태 표시줄
2. 액션바 56dp (세로 폰) — `AB:2107-2115` (태블릿 58dp, 가로 48dp). 배경 `windowBackgroundWhite` — `DA:5298`
   (낮 `#FFFFFF` `TC:79`, 밤 `#1D2733` `DB:226` / `#181819` `NI:235`).
3. (펼친 상태일 때만) 스토리 줄 81dp — `SC:119`. 스크린샷은 **접힌 상태**: 스토리가 액션바 안 제목 왼쪽으로 들어감.
4. 폴더 탭 36dp — `DA:296`. **폴더(필터)가 2개 이상일 때만** 보임 — `DA:6785`. 스크린샷엔 없음.
5. 검색칸 48dp — `DA:298`, `DA:5255`.
6. 대화 목록 (보관함 행 → 고정 대화 → 일반 대화). 구분선 없음.
7. 아래 떠 있는 유리 탭 바 (탭 높이 56, 여백 8) — `DA:293-295`. 목록 아래 여백 = 72dp(`DA:2900`).
   탭 바 위로 60dp 페이드 — `MT:394`.

---

## 2. 헤더

### 2-1. 제목
- 텔레그램: 글자가 아니라 **워드마크 벡터** `telegram_logo_2` (90 × 20.41dp) 를 ImageSpan으로 제목에 넣음 — `DA:3439-3446`,
  벡터 크기 `res/drawable/telegram_logo_2.xml:1`. 스토리 접힘 상태는 `SC`가 같은 로고를 90×22dp 칸에 직접 그림 — `SC:336-343`.
- 색: `telegram_color_dialogsLogo` (메인 탭일 때) — `DA:5263-5266`, `SC:1188`. 테마에 없으면 fallback `windowBackgroundWhiteBlackText` — `TH:3795`
  → 낮 `#1A1D21`(`TC:107`), 밤 `#FFFFFF`(`DB:89`, `NI:88`).
- 메인 탭일 때 제목 묶음 X +4dp — `DA:5264`.
- 제목 옆 이모지 상태(프리미엄) 26dp — `DA:3437`.
- 스토리 접힘일 때 제목 X = 마지막 스토리 동그라미 오른쪽 + 12dp — `SC:941-943`.
- 글자 제목(연결 중… 등 오버레이)은 20dp 굵게 — `SC:326-331`.
- **AyuGram**: 2023 공개 소스는 제목을 글자로 씀 `LocaleUtils.getActionBarTitle()` (`A:DA:2757`):
  `titleText` 0 = 앱 이름 `exteraAppName`="AyuGram"(`A:res/values/extera.xml:15`), 1 = 사용자명, 2(기본값, `EXC:188`) = 내 이름, 3 = "Chats".
  스크린샷의 "AyuGram 글자 + 마스코트" 조합은 현재 빌드 기능이라 **소스 확인 못 함**. 우리는 이 자리에 Secretgram 로고/이름.

### 2-2. 접힌 스토리 묶음 (왼쪽 위)
- 최대 3개 — `SC:650`.
- 동그라미 지름 26.33dp (`COLLAPSED_SIZE`) — `SC:142`. 펼친 상태 48dp.
- 첫 동그라미 X = 16.66dp — `DA:5235`. 다음 동그라미는 16dp씩 오른쪽 (아이템 폭 70dp `SC:112` + 오프셋 −85+29+16−14 = −54dp `SC:111,425-428`)
  → 이웃과 약 10.33dp 겹침. 겹친 부분의 링은 각도로 잘라 냄 — `SC:764-800`.
- 세로: 액션바 높이 안 가운데 `(56 − 26.33)/2` — `SC:1667,1685` (+ `FAKE_TOP_PADDING` 4dp `SC:113,443`).
- 링: 2dp 선, 대각선 그라디언트 — `SU:762-773`. 색 `stories_circle_dialog1→2`
  낮 `#2C9EFC→#2FC183`(`TC:873-874`), 밤 `#4AED55→#4DC3FF`(`DB:513-514`, `NI:534-535`).
  (스토리 셀 쪽 `stories_circle1→2`: 밤 `#39DF3C→#4DBBFF` `DB:515-516`.) 접힘 시 사진과 링 사이 1.33dp — `SC:1693`.
- 누르면 스토리 열기 / 내 스토리만 있으면 내 것 열기 — `DA:3458-3467`.

### 2-3. 오른쪽 메뉴
- 메뉴 항목: 검색(`outline_header_search`) `DA:3141`, 암호 잠금(암호 있을 때만) `DA:3193`, 다운로드(받는 중일 때만) `DA:3195-3198`, ⋮ `ic_ab_other` `DA:3365`.
- 검색 아이콘은 **검색칸이 안 보일 때만** 나타남 (`animatorSearchButtonVisible = alpha <= 0.01`) — `DA:13721`, `DA:13792-13800`.
  그래서 맨 위(검색칸 보임)에서는 ⋮ 하나만 보임 = 스크린샷과 같음. 헤더에 QR 버튼 없음.

---

## 3. 검색칸 "대화 검색"

| 항목 | 값 | 근거 |
|---|---|---|
| 칸(FrameLayout) | 높이 48dp, 좌우 여백 7dp, 위 −2dp | `DA:5255` |
| 안쪽 padding | 4dp → **보이는 알약 높이 40dp**, 화면 가장자리에서 11dp | `DA:3213` |
| 모서리 | 20dp (= 완전 알약) | `FSF:279-280`, 유리 배경도 20dp `FSF:212-215` |
| 배경 | `windowBackgroundWhiteBlackText` 의 **밤 7% / 낮 5%** 투명 → 밤 = 흰색 7%, 낮 = `#1A1D21` 5% | `FSF:280` |
| 돋보기 | `outline_search_1_24`, 24dp, 시작쪽 12dp, 색 BlackText 60% | `FSF:130-133`, `FSF:281` |
| 글자 | 15dp, 색 BlackText, 커서 `groupcreate_cursor` | `FSF:98`, `FSF:285-286` |
| 힌트 | "Search Chats"(`SearchChats` `STR:288`), 색 BlackText 50% | `DA:13730-13733`, `FSF:284` |
| 글자 시작 padding | 48dp (양쪽) | `FSF:105`, `FSF:244-258` |
| 스크롤 | 목록을 올리면 48dp 만큼 접히며 투명해짐 | `DA:13702-13721` |
| 검색 중 | 유리 배경(`topPanel`)으로 바뀜 | `DA:5077`, `DA:13719-13721`, `BBP:37-51` |

---

## 4. 대화 행 (DialogCell)

기본은 **2줄 레이아웃** (`useThreeLinesLayout` 기본 false — `messenger/SharedConfig.java:645`).

### 4-1. 크기·위치
| 항목 | 값 | 근거 |
|---|---|---|
| 행 높이 | **70dp + 1px** (구분선이 없어도 1px 더함) | `DC:174`, `DC:1070-1081` |
| 사진 | **52dp 원**, X 11dp, Y 9dp | `DC:172`, `DC:2500,2515,2518`, 원 반지름 `DC:746` |
| 이름 X | 72+4 = 76dp | `DC:173`, `DC:1422` |
| 이름 Y(위) | 14dp | `DC:4161` |
| 미리보기 X / Y | 76dp / 39dp, 최대 2줄(보낸 사람 줄 없을 때) | `DC:2514`, `DC:2768`, `DC:2838` |
| 시간 | 오른쪽에서 15dp, Y 16dp | `DC:2316`, `DC:2502` |
| 체크 | 시간 왼쪽 5dp 간격, Y 17dp, 두 체크 간격 5.5dp | `DC:2355-2370`, `DC:2506` |
| 안 읽은 숫자 | Y 38dp, 오른쪽에서 15.666dp | `DC:2505`, `DC:2563`, `DC:1280` |

### 4-2. 글자
- **실제로 쓰는 것은 paintIndex 1** (`|| true` 로 항상 이 분기) — `DC:1297-1310`:
  이름 **16dp 굵게**, 미리보기 **15dp** 보통, 미리보기 색 `chats_message_threeLines`.
- 시간 12dp — `TH:7995-7999`. 안 읽음 있고 음소거 아님 → 12dp 굵게 + 강조색, 음소거 → 12dp 굵게 회색 — `DC:5012-5014`.
- 숫자 글자 13dp 굵게 흰색 (`dialogs_countTextPaint2`) — `TH:7895`, `TH:8028`.

### 4-3. 색 (낮 / 밤 Dark Blue / 밤 Night)
| 키 | 쓰는 곳 | 낮 `TC` | 밤 `DB` | 밤 `NI` |
|---|---|---|---|---|
| `chats_name` | 이름 (`DC:4184`) | `#1A1D21` L237 | `#E9EEF4` L364 | `#F1F1F1` L378 |
| `chats_message_threeLines` | 미리보기 (`DC:1308`) | `#8E9091` L244 | `#7D8B99` L425 | `#828282` L444 |
| `chats_nameMessage` / `_threeLines` | "보낸사람:" | `#424449`(3L) L248 | `#E9EEF4` L69 | `#EBEBEB` L66 |
| `chats_date` | 시간 (`TH:8024`) | `#848688` L252 | `#737F8B` L408 | `#787878` L424 |
| `chats_date_bold` | 음소거 안읽음 시간 (fallback→`chats_date` `TH:3762`) | `#919395` L253 | =date | =date |
| `telegram_color_text` | 안읽음 시간·핀(강조) (`TH:8026,8048`), fallback `windowBackgroundWhiteBlueText4` `TH:3798` | `#298ACF` L926/L15 | `#64B5EF` L419 | `#64B5EF` L436 |
| `chats_unreadCounter` | 숫자 배경 (`TH:8031`) | `#229AF0` L230 | `#64B5EF` L81 | `#399EF3` L79 |
| `chats_unreadCounterMuted` | 음소거·보관함 숫자 (`TH:8032`) | `#BEC3C7` L231 | `#3E5263` L308 | `#454545` L321 |
| `chats_unreadCounterText` | 숫자 글자 | `#FFFFFF` L232 | (낮값) | (낮값) |
| `chats_sentCheck` | 한 체크 (`TH:8040`) | `#46AA36` L256 | `#64B5EF` L306 | `#46ADF3` L319 |
| `chats_sentReadCheck` | 읽음 두 체크 (`TH:8042-8043`) | `#46AA36` L257 | (없음→낮/강조) | `#46ADF3` L159 |
| `chats_muteIcon` | 음소거 아이콘 (`TH:8050`) | `#BDC1C4` L263 | `#4E5F6A` L462 | `#555555` L483 |
| `chats_pinnedIcon` | 칩 안 핀 (`TH:8047`) | `#919294` L241 | `#586D80` L163 | `#646464` L167 |
| `chats_draft` | "임시 저장" | `#DD4B39` L245 | `#D9FC474A` L120 | `#D9FC474A` L119 |
| `chats_actionMessage` | 입력 중 등 | `#298ACF` L251 | `#64AFE9` L386 | `#64AFE9` L402 |
| `windowBackgroundWhite` | 목록 배경 | `#FFFFFF` L79 | `#1D2733` L226 | `#181819` L235 |

강조색(accent)을 고르면 위 색 중 제외 목록에 없는 키가 HSV로 다시 칠해진다 — `TH:578`. 그래서 보라 강조를 고르면 체크·숫자·안읽음 시간이 보라가 된다.

### 4-4. 고정(pinned) 대화의 시간 칩
`DC:4205-4247`, 폭 계산 `DC:2311-2319`.
- 시간 폭에 +24dp — `DC:2314`.
- 칩: 높이 **17dp**, 모서리 **8.5dp**(완전 알약), 세로 = 시간 글자 가운데.
- 칩 왼쪽 = 시간 글자 왼쪽 −20dp, 오른쪽 = 글자 끝 +6dp → 칩 오른쪽 끝이 행 오른쪽에서 약 13dp.
- 칩 색 = **시간 글자 색 그대로, 알파 27/255 (약 10.6%)** — `DC:4229-4232`. 그래서 밤엔 "어두운 회색 칩"으로 보임.
- 핀 아이콘 `msg_pin_mini` 14×14dp (`res/drawable-xxhdpi/msg_pin_mini.webp` 42px), 칩 왼쪽 +4dp, 세로 가운데 — `DC:4220-4226`.
  색: 보통 `chats_pinnedIcon`, 안읽음+음소거 아님이면 강조 `telegram_color_text` — `DC:4217-4219`, `TH:8047-8048`.
- 고정 행 배경 덧칠은 **꺼져 있음**(주석 처리) — `DC:4086-4090`, `DC:4128-4134`. 예전 아래쪽 핀 아이콘도 없음(끌기 손잡이만 `DC:4600`).

### 4-5. 아이콘
- 음소거: `list_mute` 12×12dp (36px@xxhdpi), 이름 바로 뒤, Y 17.5dp, 색 `chats_muteIcon` — `DC:4506-4516`, `TH:7950`.
- 체크: `list_check` / `list_halfcheck` 14×12dp — `TH:7942-7946`.

### 4-6. 안 읽은 숫자
- 높이 **20.666dp**, 좌우 글자 여백 6.333dp, 최소 글자폭 8dp (→ 한 자리면 원) — `DC:1275-1284`.
- 모서리 11.5dp (높이의 절반보다 커서 완전 알약) — `DC:5386`. 글자 위 3dp — `DC:5393`.
- 음소거면 회색 — `DC:5350`.

### 4-7. 구분선
- 대화 행 `useSeparator = false` — `DAd:1031` (그리기는 `useSeparator`일 때만 `DC:4869-4890`, `Theme.dividerPaint`).
- 예전 AyuGram(텔레그램 9.6 기반)은 `useSeparator = nextDialog != null`(`A:DAd:790,795`)에 행 높이 72dp(`A:DC:135`)였다.
  → **구분선 없음·70dp는 텔레그램 현재 디자인**이다. (AyuGram/exteraGram엔 구분선 끄기 설정 `disableDividers`도 있었음 `EXC:197`, `A:DC:4012`.)

---

## 5. 보관함(Archived Chats) 행

- 이름 "Archived Chats"(`ArchivedChats` `STR:266`) — `DC:2244`, 색 `chats_nameArchived` — `DC:4179-4180`
  (낮 `#1A1D21` `TC:238`, 밤 Night `#AAAAAA` `NI:279`, Dark Blue는 없음→낮값/강조 처리).
- 사진: 회색 원 `avatar_backgroundArchived` 위에 보관함 Lottie 아이콘(36dp) — `AVD:661-664`, `TH:7803`.
  낮 `#B8C2CC`(`TC:159`), 밤 `#384B5A`(`DB:269`) / `#3C3C3C`(`NI:280`). (숨김 보관함 색 `avatar_backgroundArchivedHidden` `AVD:259-260`.)
- 미리보기: 보관된 대화 이름을 ", "로 이어 붙임, 안 읽은 대화 이름만 굵게 `chats_nameArchived` — `DC:1188-1196`.
  나머지 글자 `chats_messageArchived`/`chats_nameMessageArchived` — `DC:4279-4284`
  (낮 `#919191`/`#8B8D8F` `TC:243,247`, 밤 `#7D8B99` `DB:161` / `#828282`,`#7D7D7D` `NI:479,165`).
- 시간 없음 (`currentDialogFolderId == 0`일 때만 시간) — `DC:4205`.
- 숫자: **항상 회색**(`chats_unreadCounterMuted`) — `DC:5350`, 모양은 둥근 사각이 아니라 **왼쪽 아래 꼬리 달린 말풍선** (반지름 10.33dp) — `DC:5318`, `DC:5369-5381`, `BCP:12-44`.
- 위치: 목록 맨 위 (보관함 숨김 아닐 때). 행 높이는 일반 행과 같음.

---

## 6. 강조색(보라)은 어디서? — AyuGram 기본값인가

- 텔레그램과 2023 AyuGram 공개 소스의 기본 테마 정의가 **같다**:
  - 낮 기본 "Blue" `firstAccentIsDefault` (`TH:3985`), 밤 기본 "Dark Blue" (`TH:4006`, `currentNightTheme` `TH:4027`; AyuGram `A:TH:4356,4381`).
  - "Dark Blue" 강조 후보 첫 줄 첫 값이 보라 `0xFF927BD4` — 텔레그램 `TH:4013`, AyuGram `A:TH:4367` 동일.
    하지만 Dark Blue는 `firstAccentIsDefault`가 없어서 기본은 테마 자체 파랑(`#64B5EF` 계열)이다.
  - AyuGram(exteraGram 기반)은 안드로이드 12+에서 **Monet Light/Dark** 테마(배경화면 색에서 뽑음)를 추가 — `A:TH:4456-4475`. README도 "Made with extera's Monet theme".
- 결론: 보라는 **사용자가 고른 강조색(예: Dark Blue 보라 후보) 또는 Monet(배경화면이 보라 계열)** 으로 보인다. AyuGram 기본값이라는 근거는 없음.
  현재(비공개) 빌드가 기본을 바꿨는지는 확인 못 함.

---

## 7. 아래 유리 탭 바

### 7-1. 크기
| 항목 | 값 | 근거 |
|---|---|---|
| 탭 바 뷰 높이 | 72dp (56 + 8×2) | `DA:293-295`, `MT:401` |
| 뷰 안쪽 padding | 12dp (8+4) 사방 | `MT:326` |
| 최대 폭 | 344dp (328 + 16) | `MT:327` |
| 탭 전체 최소 폭 | 320dp (화면이 좁으면 그만큼) | `MTL:69`, `MTL:118-131` |
| → 폰에서 탭 영역 | **320dp**, 뷰 344dp, 가운데 정렬 | `MTL:144`, `MT:401` |
| 유리 배경 inset | 7.666dp (8 − 0.334) | `MT:386` |
| → **보이는 알약** | 약 **328.7 × 56.7dp**, 모서리 **28dp**, 화면 아래(내비 바 위) 약 7.7dp 띄움 | `MT:385-386` |
| 탭 하나 높이 | 48dp (72 − 24) → 알약 안쪽 4.33dp 여백 | `MTL:61` |
| 탭 폭 | 글자폭 + 양옆 16dp(좁으면 8, 4) 후 320dp까지 늘림 → 4탭이면 대략 80dp씩 | `MTL:45-46`, `MTL:94-131` |
| 아래 페이드 | 60dp | `MT:394` |

넓은 폰(예: 411dp)에서는 알약 양옆이 약 41dp씩 비어 "좁은" 탭 바가 된다 = 스크린샷.

### 7-2. 유리 배경 색 (`mainTabs`) — `BBP:21-34`
- 채움: `windowBackgroundWhite` 위에 놓았을 때 `glass_targetMainTabs`가 되도록 계산한 반투명색, 알파 0.85(liquid glass 켬) / 0.76.
  target: 낮 `#FFFFFF`(`TC:914`), 밤 `#202E3E`(`DB:508`) / `#232324`(`NI:529`).
- 테두리 0.4dp: 위 `0x11000000`(낮)/`0x06FFFFFF`(밤), 아래 `0x20000000`/`0x11FFFFFF`.
- 그림자 2.667dp, y 0.85dp, `0x20000000`/`0x04FFFFFF`.

### 7-3. 탭 (순서·문구)
`MT:329-334`, `MT:1111-1115`.
1. 대화 `MainTabsChats` "Chats" (`STR:10626`) — 아이콘 Lottie `tab_chats`
2. 연락처 `MainTabsContacts` "Contacts" (`STR:10624`) — `tab_contacts`
3. 설정 `Settings` "Settings" (`STR:166`) — `tab_settings`. (통화 탭 켜면 이 자리가 "Calls"로 바뀜, 기본 꺼짐 `messenger/UserConfig.java:316`)
4. 프로필 `MainTabsProfile` "Profile" (`STR:10627`) — **내 사진** 22dp 원 — `GTV:431-449`
- 길게 누르기: 대화=폴더 선택, 연락처=메뉴, 프로필=계정 전환 — `MT:335-338`.

### 7-4. 탭 안 배치·색 — `GTV`
- 아이콘 24dp, 위 4dp — `GTV:423`. (프로필 사진 22dp, 위 5dp — `GTV:443`)
- 글자 12dp 굵게(좁으면 12/12/10), 위 28.33dp, 가운데 — `GTV:88-96`, `MTL:45`. 선택 탭 글자 Extra Bold — `GTV:233-238`.
- 색: 안 선택 `glass_tabUnselected`, 선택 아이콘 `glass_tabSelected`, 선택 글자 `glass_tabSelectedText` — `GTV:285-287`.
  낮 `#1A1D21` / `#1A91E6` / `#0D7FCF` (`TC:916-918`). 밤 테마엔 키가 없어 fallback — `TH:3791-3793`:
  안 선택 = `windowBackgroundWhiteBlackText`(흰색), 선택 = `chat_messagePanelSend`(`#229AF0` `DB:155`, 강조색 따라 바뀜).
- **선택 강조**: 탭 전체(약 80×48dp)에 모서리 = 짧은 변/2 인 알약, 색 `glass_tabSelected` **9%** — `GTV:152-160`. 선택 애니 0.6→1 크기.

### 7-5. 배지 (대화 탭 "36") — `GTV:174-212`
- 중심 X = 탭 가운데 + 11dp, 중심 Y = 10dp.
- 높이 16dp, 폭 = max(16dp, 글자폭 + 8dp), 모서리 8dp, 둘레 1.33dp 투명 테두리(배경 파냄, 바깥 반지름 9.333dp).
- 배경 `telegram_color`(강조색, 낮 `#229AF0` `TC:925`; 밤 fallback `chat_messagePanelSend` `TH:3797`), 오류면 `fill_RedNormal` 쪽으로 섞음.
- 글자 10dp 굵게 흰색 — `GTV:98-103`.
- 숫자 = 전체 안 읽은 대화 수 (`getMainUnreadCount`), 천 단위 콤마 — `MT:418-430`.

---

## 8. 연필 버튼(FAB)

- 텔레그램: 새 대화 버튼 48dp `filled_fab_compose_32` (`DA:8830`), 오른쪽 20dp, 아래 14dp + 탭 바 높이(64dp) 위 — `FFB:226-230`, `DA:2901`.
  그 위에 스토리 작은 버튼 48dp — `DA:4651-4655`.
- 기본 **보임**, 아래로 스크롤하면 숨김, 위로 올리면 다시 — `DA:4455-4466`, `DA:8783-8792`, `DA:11097-11116`.
- 스크린샷에 없음 → 스크롤한 상태이거나 AyuGram이 숨긴 것. 어느 쪽인지 **확인 못 함**.
  (2023 AyuGram에는 FAB 모양 옵션 `squareFab` 기본 true 가 있었음 — `EXC:192`.)

---

## 9. AyuGram이 대화 목록에 한 것 (2023 공개 소스 기준)

- 메시지 필터(정규식)에 걸린 미리보기를 흐리게: `AyuFilter.isFiltered` → `AyuUtils.blurify` — `A:DC:2951-2955`.
- exteraGram 기반 설정: 구분선 끄기 `disableDividers`(기본 false `EXC:197`), 사진 모서리 `avatarCorners`(기본 30 = 원 `EXC:181`),
  "모든 대화" 탭 숨기기 `hideAllChats`, 폴더 탭 숫자 `tabCounter`, 탭 스타일 `tabStyle`(기본 4), 제목 `titleText`(기본 2=내 이름 `EXC:188`),
  당겨서 보관 `archiveOnPull`, 보관 해제 스와이프 끄기 `disableUnarchiveSwipe` (`EXC:177-198`, 사용 `A:DA:771-775,1855,2006,2919,5429-5434`).
- 유령 모드(Ghost mode) 표시: 2023 소스의 대화 목록(`A:DA`, `A:DC`)에는 **유령 표시 없음**. 서랍 메뉴에 유령 켜기/끄기 버튼(`showGhostToggleInDrawer` 기본 true `AYC:109`)만 있었는데,
  텔레그램 12.4는 서랍(햄버거)을 없앴다. 현재 빌드가 헤더/목록에 유령 표시를 넣었는지는 **확인 못 함**.
- 삭제/수정 메시지 표시는 대화 화면 쪽(삭제 표시 기본 "🧹" `AyuConstants.java:47`, 수정 표시 기본 = 텔레그램 "edited" 문구) — 목록에는 없음.

---

## 10. 확인 못 한 것

1. 현재 AyuGram(텔레그램 12.x 기반) 소스가 공개돼 있지 않음 → 제목 "AyuGram"+마스코트, 유령 표시, FAB 숨김 여부, 기본 강조색 변경 여부 모두 확인 못 함.
2. 보라 강조가 어떤 값인지(Dark Blue 보라 `#927BD4`인지 Monet인지 사용자 지정인지) 스크린샷만으로는 모름.
3. 스크린샷 밤 배경이 "Dark Blue"(`#1D2733`)인지 "Night"(`#181819`)인지 Monet인지 모름 → 둘 다 표에 적음.
4. 유리 배경 실제 합성색(`solveSrcColor` 결과)은 계산 함수만 봤고 최종 값은 안 뽑음 (`BBP:23-28`).
5. 스토리 링 "읽음(회색)" 색은 안 봤음 (`SU` 나머지).

---

## 11. 핵심 15가지

1. 대화 행 = **70dp + 1px**, 사진 **52dp 원**(X 11, Y 9), 글자 시작 X **76dp** (`DC:174,1070-1081,2500-2518`).
2. 이름 **16dp 굵게(Medium)**, 미리보기 **15dp**, 시간 **12dp** (`DC:1297-1310`, `TH:7995`).
3. 행 사이 **구분선 없음**, 고정 행 배경 덧칠 없음 — 텔레그램 현재 디자인 (`DAd:1031`, `DC:4086-4090`).
4. 고정 대화 시간 칩: 높이 **17dp**, 모서리 8.5dp, 시간색 **알파 27/255**, 왼쪽에 14dp 핀(+4dp), 글자 왼쪽 20dp·오른쪽 6dp 여백 (`DC:4205-4247`).
5. 안 읽은 숫자: 높이 **20.666dp**, 좌우 6.333dp, 모서리 11.5dp, 13dp 굵게 흰색; 음소거·보관함은 회색 (`DC:1275-1284,5350,5386`).
6. 보관함 숫자는 **꼬리 달린 말풍선 모양** (`BCP`, `DC:5369-5381`), 보관함 사진은 회색 원(밤 `#384B5A`/`#3C3C3C`).
7. 액션바 **56dp**, 배경 `windowBackgroundWhite`, 그 아래 검색칸 **48dp 칸 / 보이는 알약 40dp**, 좌우 11dp, 모서리 20dp (`AB:2114`, `DA:5255,3213`, `FSF:280`).
8. 검색칸 배경 = 글자색(흰/검) **밤 7% / 낮 5%**, 돋보기 24dp 60%, 힌트 15dp 50% "Search Chats" (`FSF:280-284`).
9. 검색칸이 보이면 헤더 검색 아이콘은 숨김 → 헤더엔 ⋮ 만 (`DA:13721,13792-13800`).
10. 스토리 접힘: 최대 3개, **26.33dp**, X 16.66dp부터 16dp 간격(10.33dp 겹침), 링 2dp 그라디언트, 제목은 마지막 원 +12dp (`SC:142,650,941`, `DA:5235`).
11. 폴더 탭(36dp)은 **폴더 2개 이상일 때만** (`DA:296,6785`).
12. 탭 바: 탭 영역 **320dp**, 보이는 유리 알약 약 **329 × 57dp, 모서리 28dp**, 가운데, 내비 바 위 약 7.7dp (`MT:326-327,385-386`, `MTL:69`).
13. 탭 4개 = Chats / Contacts / Settings / Profile(내 사진 22dp); 통화 탭 켜면 Settings 자리가 Calls (`MT:329-334,1111-1115`).
14. 선택 탭 = 탭 전체 알약에 `glass_tabSelected` **9%**; 배지 = 16dp 높이, 모서리 8dp, 강조색 배경, 10dp 흰 글자, 탭 가운데 +11dp·위 10dp (`GTV:152-212`).
15. 보라 강조는 **AyuGram 기본값 아님** — 기본 테마 정의가 텔레그램과 같고(`TH:4013` = `A:TH:4367`), 보라는 사용자 강조색이나 Monet으로 보임. 제목 글자+마스코트는 AyuGram 현재 빌드(소스 비공개)라 확인 못 함; 우리는 Secretgram 로고.

---

## 12. AyuGram 설정 목록 ("AyuGram Preferences", 2023 공개 소스)

화면 순서 = `AYP:81-131`, 문구 = `AYX`, 저장 키·기본값 = `AYC:73-119`.
제목 `AyuPreferences` "AyuGram Preferences" (`AYX:3`, `AYP:333`).

**Ghost essentials** `GhostEssentialsHeader` (`AYX:4`)
- `GhostModeToggle` "Ghost Mode" — 펼치기 + "n/4" 표시, 스위치로 4개 한 번에 (`AYX:83`, `AYP:430-437`). 켜짐 판정 `AYC:125-127`.
  - `DontSendReadPackets` "Don't read messages" — 키 `sendReadPackets`(기본 true=보냄) (`AYX:5`, `AYP:443-444`)
  - `DontSendOnlinePackets` "Don't send online" — `sendOnlinePackets`(true) (`AYX:6`)
  - `DontSendUploadProgress` "Don't send typing" — `sendUploadProgress`(true) (`AYX:7`)
  - `SendOfflinePacketAfterOnline` "Immediate offline after online" — `sendOfflinePacketAfterOnline`(false) (`AYX:8`)
- `MarkReadAfterSend` "Send read status after reply" — `markReadAfterSend`(true) (`AYX:9`). 아래와 서로 배타 (`AYP:224-245`)
- `UseScheduledMessages` "Schedule messages" — `useScheduledMessages`(false) (`AYX:10`)

**Spy essentials** `SpyEssentialsHeader` (`AYX:11`)
- `SaveDeletedMessages` "Save deleted messages" — `saveDeletedMessages`(true) (`AYX:12`)
- `SaveMessagesHistory` "Save edits history" — `saveMessagesHistory`(true) (`AYX:13`)
- `MessageSavingBtn` "Message Saving Preferences" → 하위 화면 (`AYX:14`, `AYP:252-253`):
  - `MessageSavingMediaHeader` "Media": `MessageSavingSaveMedia` "Save media"(`saveMedia` true, 힌트 `MessageSavingSaveMediaHint` "Click for more"),
    `MessageSavingSaveMediaInPrivateChats` "…in private chats"(true), `…InPublicChannels` "…in public channels"(false),
    `…InPrivateChannels` "…in private channels"(true), `…InPublicGroups` "…in public groups"(false), `…InPrivateGroups` "…in private groups"(true) (`AYX:15-22`, `AYC:86-91`)
  - `MessageSavingOtherHeader` "Other": `MessageSavingSaveFormatting` "Save formatting"(true), `MessageSavingSaveReactions` "Save reactions"(true),
    `MessageSavingSaveForBots` "Save in bot dialogs"(true) (`AYX:23-26`, `AYC:92-95`)

**Useful features** `QoLTogglesHeader` (`AYX:27`)
- `KeepAliveService` "AyuGram Push Service" — `keepAliveService`(true) (`AYX:28`)
- `DisableAds` "Disable ads" — `disableAds`(true) (`AYX:29`)
- `LocalPremium` "Local Telegram Premium" + " β" — `localPremium`(false) (`AYX:30`, `AYP:419`)
- `RegexFilters` "Message Filters" + "n `RegexFiltersAmount` filters", 스위치 `regexFiltersEnabled`(false) → 하위 화면
  (`RegexFiltersHeader` "Filters", `RegexFiltersEnableInChats` "Enable in chats"(false), `RegexFiltersCaseInsensitive` "Case insensitive expressions"(true),
  `RegexFiltersAdd` "Add filter", `RegexFiltersEdit` "Edit filter") (`AYX:40-49`, `AYP:262-269,456-458`, `AYC:101-103`)

**Customization** `CustomizationHeader` (`AYX:31`)
- `DeletedMarkText` "Deleted mark" — `deletedMarkText`, 기본 "🧹" (`AYX:32`, `AYP:280-288`)
- `EditedMarkText` "Edited mark" — `editedMarkText`, 기본 = 텔레그램 `EditedMessage` (`AYX:33`, `AYP:289-297`)
- `ShowGhostToggleInDrawer` "Show ghost mode toggle" — `showGhostToggleInDrawer`(true) (`AYX:34`)
- `ShowKllButtonInDrawer` "Show kill app button" — `showKillButtonInDrawer`(false) (`AYX:35`)

**AyuSync** `AyuSyncHeader` (`AYX:50`)
- `AyuSyncStatusTitle` "Sync status" + 상태(`AyuSyncStatusOk` "connected" 등) → 하위 화면
  (`AyuSyncServerURL` "Server URL", `AyuSyncServerToken` "Access token", `AyuSyncEnable` "Enable synchronization"(`syncEnabled` false),
  `AyuSyncUseSecureConnection` "Use HTTPS & WSS", `AyuSyncForceSync` "Force sync clients", `AyuSyncDeviceIdentifier` "Device ID" 등) (`AYX:50-71`)

**Debug** `SettingsDebug`
- `WALMode` "Enable WAL mode" — 키 `walMode`(true) (`AYX:72`, `AYC:119`; 쓰기는 `"WALMode"` 키 `AYP:301` — 읽기/쓰기 키 대소문자가 다름)
- `ClearAyuDatabase` "Clear Ayu Database" (+ DB 크기, 빨강) → 알림 `ClearAyuDatabaseNotification` "AyuGram database cleared" (`AYX:73-74`)
- `EraseLocalDatabase` "Erase Local Database" (빨강) → `RestartRequired` (`AYX:75`)

**대화 화면/메뉴 쪽 추가 문구** (`AYX:80-99`): `EnableGhostMode` "Enable Ghost", `DisableGhostMode` "Disable Ghost", `KillApp` "Kill App",
`GhostModeEnabled` "Ghost mode turned on", `GhostModeDisabled` "Ghost mode turned off", `EditsHistoryTitle` "Edits history",
`EditsHistoryMenuText` "History", `ReadUntilMenuText` "Read until", `DeleteKeepLocally` "Keep locally",
`ReadConfirmationBoxQuestion` "Do you want to read all messages?", `DeleteDateMenuText` "Delete Date",
`LikelyOfflineStatus` "offline ?", `GhostModeShortcut` "Enter with Ghost", `SettingsShowMessageSeconds` "Show message seconds",
`ContextCopyID` "Copy ID", `ContextHideMessage` "Hide", `StickerConfirmation`/`GIFConfirmation`/`VoiceConfirmation` "Confirmation when sending …" (`AYX:77-79`),
`SettingsShowID` "Show peer ID", `SettingsRecentStickersCount` "Recent stickers count" (`AYX:36-38`).

주의: 유령 모드·삭제 메시지 저장·로컬 프리미엄은 상대방 몰래 하는 기능(서비스 약관 위반 성격, AyuGram 설명 `AYX:102` "ToS breaking features")이라
우리 앱에 넣을지는 정원 결정 + **변호사 확인 필요**.
