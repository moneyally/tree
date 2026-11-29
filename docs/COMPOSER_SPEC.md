# 기준 앱 채팅 입력창(Composer) 명세 (COMPOSER_SPEC)

기준 앱(오픈소스 GPL 메신저, Android)의 채팅 하단 입력창("input bar")을 Jetpack Compose로
다시 만들 수 있도록 치수·색·동작을 소스에서 그대로 읽어 적은 문서.

- 근거: 기준 앱 소스 sparse clone, HEAD `21f7d109da6a` (2026-11-12 커밋). 2026-11-29에 읽음.
- 이 문서는 읽기 전용 조사 결과다. 기준 앱 코드를 옮겨 오면 GPL이 된다(CLAUDE.md 규칙 2):
  치수·색 값·문구 키는 사실(값)로 참고하고, 코드는 우리 것으로 새로 쓴다.
- 이 빌드는 **"glass" 디자인**이다. 예전 앱처럼 화면 폭 전체를 덮는 흰 바 + 그림자가 아니라,
  화면 가장자리에서 7dp 떨어진 **둥근 유리 알약(island) 하나** 안에 이모지·입력칸·첨부·보내기/마이크가 모두 들어간다.
  인터넷의 예전 스크린샷과 다르니 주의.

### 줄 번호 약어

| 약어 | 파일 (`TMessagesProj/src/main/java/org/telegram/` 아래) |
|---|---|
| `EV` | `ui/Components/ChatActivityEnterView.java` |
| `CA` | `ui/ChatActivity.java` |
| `IVC` | `ui/Components/chat/ChatInputViewsContainer.java` |
| `BBD` | `ui/Components/blur3/drawable/BlurredBackgroundDrawable.java` |
| `BCP` | `ui/Components/blur3/drawable/color/BlurredBackgroundColorProviderThemed.java` |
| `AIV` | `ui/Components/ChatActivityEnterViewAnimatedIconView.java` |
| `RC` | `ui/Components/ChatReplyContainer.java` |
| `CBL` | `ui/Components/chat/layouts/ChatActivityChannelButtonsLayout.java` |
| `FADE` | `ui/Components/chat/layouts/ChatActivityFadeView.java` |
| `RAP` | `ui/Components/RecordedAudioPlayerView.java` |
| `UCT` | `ui/Components/UnreadCounterTextView.java` |
| `BMV` | `ui/bots/BotCommandsMenuView.java` |
| `TH` | `ui/ActionBar/Theme.java` |
| `TC` | `ui/ActionBar/ThemeColors.java` (낮 기본값) |
| `NIGHT` | `TMessagesProj/src/main/assets/night.attheme` (밤) |
| `STR` | `TMessagesProj/src/main/res/values/strings.xml` |
| `AU` | `messenger/AndroidUtilities.java` |

아이콘 크기는 `res/drawable-mdpi/*.webp`의 픽셀 크기(= dp)를 잰 값이다(벡터는 xml의 width/height).

---

## 1. 전체 레이아웃

### 1.1 층 구조 (바깥 → 안)

```
contentView (화면)
 ├─ chatListView (메시지 목록, 화면 전체 높이)
 ├─ chatActivityFadeView  ← 화면 아래쪽 흐림+페이드 (1.5)
 └─ chatInputViewsContainer (MATCH_PARENT)                       CA:8128
     ├─ [유리 알약 배경을 직접 그림]                               IVC:258-287
     ├─ inputIslandBubbleContainer (WRAP, BOTTOM)                 IVC:42-44
     │    ├─ ChatActivityEnterView  margin L/R 7dp, BOTTOM         CA:8116
     │    │    ├─ topView (답장/수정/전달/링크 패널) 48dp            CA:8195
     │    │    └─ textFieldContainer (paddingTop 1dp, topMargin 1dp, 추가 9dp)  EV:2686-2689, EV:6576-6579
     │    │         ├─ messageEditTextContainer (rightMargin 44dp)  EV:2732
     │    │         │    ├─ emojiButton 44×44 LEFT, leftMargin 2   EV:2789
     │    │         │    ├─ messageEditText                         EV:5880
     │    │         │    ├─ attachLayout (WRAP×44, RIGHT, rightMargin 44)  EV:2828
     │    │         │    │    └─ [suggest][bot][gift][notify] 각 44×44
     │    │         │    ├─ attachButton 44×44 RIGHT                EV:2874
     │    │         │    ├─ scheduledButton 44×44 RIGHT             EV:3771
     │    │         │    ├─ recordPanel / recordedAudioPanel 44 높이
     │    │         │    └─ senderSelectView / botCommandsMenuButton (LEFT)
     │    │         └─ sendButtonContainer 100×44 RIGHT|BOTTOM       EV:3035
     │    │              ├─ audioVideoButtonContainer 44×44 (마이크/영상) EV:3313
     │    │              ├─ cancelBotButton 44×44                   EV:3528
     │    │              ├─ sendButton 100×44                       EV:3572
     │    │              ├─ slowModeButton 74×44                    EV:3606
     │    │              └─ expandStickersButton 44×44              EV:4047
     │    ├─ bottomOverlay (제한 문구) 44 높이, margin 7            CA:8402
     │    └─ bottomChannelButtonsLayout (Join/Mute) 56 높이          CA:8491
     └─ inAppKeyboardBubbleContainer (이모지/스티커 패널 자리)      IVC:46-54
```

`DEFAULT_HEIGHT = 44` (EV:6568). 거의 모든 버튼 칸이 44×44dp다.

### 1.2 유리 알약(island)의 위치·크기

| 항목 | 값 | 근거 |
|---|---|---|
| 좌우 여백(화면 끝 → 알약 끝) | **7dp** 양쪽 | 입력창 margin 7 (CA:8116), 배경 drawable padding 7 (IVC:82) + bounds 가로 전체 (IVC:269-273) |
| 아래 여백(시스템 바/키보드 위 → 알약 아래) | **9dp** (`INPUT_BUBBLE_BOTTOM`) | IVC:31, IVC:192, IVC:240-242 |
| 알약 모서리 반지름 | **22dp** (`INPUT_BUBBLE_RADIUS`) → 44dp 높이일 때 완전한 캡슐 | IVC:28, IVC:83 |
| 알약 높이 | `max(입력칸 높이 + topView 높이×보임정도, 44dp)` | CA:47161-47181, EV:15917-15927 |
| 입력칸(텍스트 영역) 최소 높이 | 44dp | EV:2695 |
| 알약 그리기 영역 | bounds를 세로 −7dp 늘리고(IVC:275) padding 7로 다시 줄임(BBD:454-456) → 결과적으로 정확히 알약 높이 | IVC:269-278 |
| 채널 하단 버튼이 있을 때 | 알약 좌우를 버튼 폭만큼 줄임(`setInputBubbleOffsets`) | CA:8487-8489, IVC:226-230 |
| 아래 bottom inset | `maxBottomInset` = 내비게이션 바 또는 IME 중 큰 값(애니메이션) | IVC:161-162 |

알약은 입력창이 커지면(여러 줄, 답장 패널) **위로** 자란다(아래 끝 고정). 높이 변화는
`ChatListItemAnimator.DEFAULT_INTERPOLATOR/DURATION`으로 애니메이션 (EV:15867-15868).
`ChatActivityEnterView.shouldDrawBackground = false` (CA:8099) → 예전 방식의 흰 바·`chat_composeShadowDrawable`
(EV:4783-4811)은 채팅 화면에서 **그려지지 않는다**.

### 1.3 유리(glass) 재질

배경색 공급자: `BlurredBackgroundColorProviderThemed(key_chat_messagePanelBackground)` (CA:3583-3597).

| 항목 | 값 | 근거 |
|---|---|---|
| 채움 색 | `chat_messagePanelBackground` × 알파 | BCP:95-98 |
| 알파 | Liquid Glass 켜짐 0.85, 꺼짐 0.76 | BCP:20 |
| 낮(밝은) 테마 덮어쓰기 | 알파를 **216 (0xD8)** 로 고정 | CA:3590-3593 |
| 흐림(blur) 꺼짐(설정/구형 기기) | 같은 색을 **불투명(255)** 으로 | CA:3586-3588 |
| 테두리(rim) 위쪽 | 두께 1dp | BBD:86 |
| 테두리 아래쪽 | 두께 0.667dp (2/3) | BBD:87 |
| 테두리 색 – 밝은 테마 | 위 `0xFFFFFFFF`, 아래 `0xFFFFFFFF` | BCP:104-107 |
| 테두리 색 – 어두운 테마 | 위 `0x28FFFFFF`, 아래 `0x14FFFFFF` | BCP:100-103 |
| 그림자 – 밝은 테마 | `0x20000000`, 반지름 1dp, dx 0, dy 0.333dp | BCP:107, BBD:89-91 |
| 그림자 – 어두운 테마 | 없음(0) | BCP:103 |
| 밝음/어두움 판정 | 배경색 perceived brightness < 0.721 이면 어두움 | BCP:80-83 |
| "Compact" 모드(설정) | 테두리 대신 외곽선 `chat_compact_inputGlassOutline` 0.6dp + 그림자 `chat_compact_glassShadow` 반지름 2.25dp dy 1dp | BCP:38-78, CA:3597 |
| 흐림 원본 | 메시지 목록+배경화면을 렌더노드로 캡처, Android 12+(S)에서만 실시간 흐림 | CA:2599-2631 |

Compose 구현 팁: Android 12+면 `RenderEffect.createBlurEffect`/Haze류로 뒤 내용을 흐리고 위 반투명 색을 덮으면 된다.
"liquid glass"(굴절) 효과는 셰이더(`LiquidGlassEffect`)로 별도 — 필수 아님, 흐림+반투명+얇은 흰 테두리면 대부분 같은 인상.

### 1.4 키보드/이모지 패널 쪽 유리

- 앱 내 패널(이모지/스티커/봇 키보드) 뒤: 위 모서리 **29dp** 둥근 frosted 유리 (`INPUT_KEYBOARD_RADIUS`), 두께 32dp, 강도 0.4. IVC:29, IVC:86-92.
- 화면 하단 둥근 모서리가 있는 기기는 그 반지름을 아래 모서리에 적용 (IVC:175-188).

### 1.5 채팅 위에 얹히는 방식 (페이드)

- `chatActivityFadeView`가 화면 아래쪽에 **흐린 배경화면 사본을 48dp 높이로 페이드** 해서 깐다 (CA:7022-7027, FADE:53-59).
- 페이드 영역 높이 = `navInset + 9dp + 알약높이 + 7dp (+ 토픽 탭)` (CA:47211-47216).
- 즉, 메시지가 알약 뒤로 스크롤될 때 아래로 갈수록 흐려지며 사라진다. 알약 자체엔 별도 drop shadow 없음(1.3의 1dp 그림자뿐).
- 메시지 목록 아래 padding도 알약 높이에 맞춰 계속 갱신된다 (CA:47203-47207 `checkUi_chatListViewPaddings`).

### 1.6 입력칸(EditText)

| 항목 | 값 | 근거 |
|---|---|---|
| 글자 크기 | **18dp** (`COMPLEX_UNIT_DIP`) | EV:5869 |
| 최대 줄 수 | **6** (그 이상은 칸 안에서 스크롤) | EV:5868 |
| 여러 줄 | `setSingleLine(false)`, `TYPE_TEXT_FLAG_MULTI_LINE | CAP_SENTENCES` | EV:5865-5867 |
| gravity | BOTTOM (글이 아래에서 쌓임) | EV:5870 |
| padding | 위 9dp, 아래 10dp, 좌우 0 | EV:5871 |
| font padding | `includeFontPadding = false` | EV:5863 |
| 배경 | 없음(null) — 알약 유리 위에 직접 | EV:5872 |
| 위치 | 왼쪽 margin **52dp**, 오른쪽 margin **50dp**(채팅) / 2dp, 아래 margin 1.5dp | EV:5880 |
| 오른쪽 margin 동적 | 첨부만 보임 50dp · 봇/알림/예약 중 하나 더 98dp · 봇+예약+첨부 146dp · 글 입력중(첨부 숨김) 2dp(예약 있으면 50) | EV:8881-8911 |
| 수정 모드 오른쪽 margin | 4dp | EV:10182-10186 |
| 글자 색 | `chat_messagePanelText` | EV:5873 |
| 힌트 색 | `chat_messagePanelHint` | EV:5876-5877 |
| 커서 색 | `chat_messagePanelCursor` | EV:5878 |
| 선택 핸들 색 | `chat_TextSelectionCursor` | EV:5879 |
| 선택 영역 색 | `chat_inTextSelectionHighlight` | EV:5875 |
| 링크 색 | `chat_messageLinkOut` | EV:5874 |
| 스크롤 시 위/아래 페이드 | 칸이 스크롤 가능하면 위·아래 13dp 구간을 DST_OUT 그라디언트로 지움, 280ms 페이드 | EV:15754-15808 |
| 3줄 이상 + 내용 있음 | 왼쪽 위에 AI 버튼, 오른쪽 위에 "전체 편집기"(iv_fullscreen) 버튼 등장 (44×44, 420ms, scale 0.6→1) | EV:5832-5837, EV:2885-2964, EV:6135-6205 |

입력칸 높이 계산(참고): 18dp 글자 한 줄 + 위 9 + 아래 10 + 아래 margin 1.5 ≈ 44dp. 한 줄일 때 알약이 정확히 44dp가 되도록 맞춘 값.

### 1.7 보내기/마이크 버튼 — 알약 **안쪽** 오른쪽

예전 앱처럼 "알약 밖 별도 동그라미"가 **아니다**. 알약 안 오른쪽 끝 44×44 칸에, 3dp 안쪽으로 **38dp 파란 원**이 그려진다.

| 항목 | 값 | 근거 |
|---|---|---|
| 원 지름 | 38dp, 반지름 19dp | EV:3292-3296, EV:15737-15751 |
| 칸 끝에서 여백 | 오른쪽 3dp, 아래 3dp | EV:3294-3301, EV:15740-15750 |
| 원 색 | `chat_messagePanelSend` | EV:3293, EV:15675 |
| 아이콘 색 | 흰색 (`Color.WHITE`) | EV:6682-6683, EV:15663 |
| 마이크 아이콘 | Lottie 24dp (`R.raw.voice_and_video`), padding 10dp | EV:3491, EV:3509-3511, AIV:166 |
| 보내기 아이콘 | `send_plane_24` (벡터 24×24dp) | EV:3539 |
| 예약 모드 보내기 아이콘 | `input_schedule` (28×28) | EV:3539 |
| 마이크 금지(음성 금지 채팅/상대 설정) | 원 안 그림, 아이콘 `input_mic`/`input_video` 외곽선(28dp, inset 7.5dp)·색 `glass_defaultIcon`, 전체 alpha 0.5 | EV:3284, EV:3494-3500, EV:6680-6683 |
| 스티커 패널 펼침 버튼 보일 때 | 파란 원이 `1 − expandAlpha` 로 줄어듦 | EV:3285-3290, EV:3305 |
| 눌림 | `ButtonBounce`(살짝 눌려 들어감) | EV:15362, EV:15385-15388 |

알약 오른쪽 끝 = 화면 − 7dp, 그래서 **원의 중심은 화면 오른쪽 끝에서 7 + 3 + 19 = 29dp**, 아래 끝에서 3 + 19 = 22dp 위.

### 1.8 좌우 간격 요약 (한 줄, 빈 입력칸 기준, 왼쪽→오른쪽)

```
|7| [emoji 44, leftMargin 2] [text: 52dp부터 시작 ...] [attach 44] [mic 44] |7|
     └ 리플: 42×38 알약(19dp)        hint "Message"        리플 원 20dp   38dp 파란 원
```
- 이모지 칸: 입력창 왼쪽 + 2dp, 44×44, padding 7.5dp. EV:2748-2749, EV:2789.
- 텍스트 시작: 52dp (= 2 + 44 + 6). EV:5880.
- 첨부 칸: 메시지 영역 오른쪽 끝(= 보내기 칸 44dp 왼쪽)에 붙음. EV:2732, EV:2874.
- 추가 버튼(attachLayout)은 첨부 칸 **왼쪽**에 44dp씩 (LinearLayout, 새 버튼은 index 0 = 가장 왼쪽에 추가). EV:2828, EV:3813, EV:3865, EV:3956.

---

## 2. 버튼별 명세와 보이는 조건

공통: 아이콘 tint는 거의 모두 **`glass_defaultIcon`** (MULTIPLY 또는 SRC_IN; 흰/검은 마스크 아이콘이라 결과는 같은 색).
리플은 `Theme.createSelectorDrawable(listSelector)` = **반지름 20dp 원 리플** (TH:4938-4940, TH:4953-5025), 예외는 따로 적음.

### 2.1 이모지 버튼 (`emojiButton`)

| 항목 | 값 | 근거 |
|---|---|---|
| 크기/위치 | 44×44, LEFT|BOTTOM, leftMargin 2dp | EV:2789 |
| padding | 7.5dp 사방 | EV:2748-2749 |
| 아이콘 | Lottie, 기본 크기 32dp (`ChatActivityEnterViewAnimatedIconView(context)` → 32) | AIV:41-43 |
| tint | `glass_defaultIcon`, SRC_IN | EV:2750 |
| 리플 | `createInsetRoundRectDrawable(listSelector, 19dp, 1dp, 3dp)` → 좌우 1dp·위아래 3dp 안쪽의 42×38dp, 반지름 19dp 알약 | EV:2751, TH:5032-5036 |
| 상태 | SMILE / STICKER / GIF / KEYBOARD | AIV:189-196 |
| 전환 애니 | Lottie: smile↔keyboard, sticker↔keyboard, keyboard→gif, gif↔smile, smile↔sticker 등 | AIV:165-177 |

아이콘 선택 규칙 (EV:13159-13202):
1. 패널이 열려 있고(이모지 패널) → **KEYBOARD** (텍스트 금지 채팅이면 바꾸지 않음).
2. 아니면 마지막 패널 페이지(`selected_page`)로: 0(이모지) 또는 스티커·GIF 둘 다 불가 → **SMILE**.
3. 입력칸에 글이 있으면 → **SMILE**.
4. 글 없음 + 마지막 페이지 1 → **STICKER**, 그 외 → **GIF**.
5. 텍스트 금지(`!sendPlainEnabled`)인데 SMILE이면 → GIF. 스티커 금지인데 SMILE 아니면 → SMILE.

누르면: 서식 모드면 서식 메뉴(§8), 제한이면 제한 안내(§3.3), 패널 닫혀 있으면 이모지 패널 열기, 열려 있으면 키보드로 (EV:2752-2788).
텍스트와 스티커가 모두 금지면 alpha 0.5 (EV:6665-6667).

**안 읽은 스티커 점**: `getTag() != null` 이고 스티커세트 안 읽음이 있으면 중심에서 (+9dp, −8dp)에 반지름 5dp 점, 색 `chat_emojiPanelNewTrending` (EV:2736-2744, EV:2641).
⚠ 이 빌드에서 `emojiButton.setTag(...)` 호출을 EV·CA 어디에서도 찾지 못했다 → **현재는 점이 그려지지 않는 죽은 코드로 보임**. 구현 불필요(애매).

### 2.2 첨부 버튼 (`attachButton`, 클립)

| 항목 | 값 | 근거 |
|---|---|---|
| 아이콘 | `msg_input_attach2` (24×24) | EV:2872 |
| 크기 | 44×44, RIGHT|BOTTOM (메시지 영역 오른쪽 끝) | EV:2874 |
| tint / 리플 | `glass_defaultIcon` / 20dp 원 | EV:2871, EV:2873 |
| 동작 | `delegate.didPressAttachButton()` → ChatActivity가 첨부 시트(ChatAttachAlert) 열기 | EV:2875-2880 |
| 비활성 | alpha < 0.5면 터치 무시 | EV:2864-2868 |
| **글을 입력하면 숨김** | alpha 0, scale 0.5 (100ms) — 이 빌드는 글이 있으면 클립도 사라진다 | EV:8262-8282, EV:8445-8449 |
| 빈 칸으로 돌아오면 | alpha 1, scale 1 (100ms) | EV:8688-8696 |
| 녹음 중 | 숨김 (alpha 0, scale 0.5) | EV:9090-9094 |
| 예외 | 예약 메시지 화면·댓글·토픽 사이드바일 때는 클립이 입력창 옆 "side button"으로 빠지고, 글 입력 중에도 캡션이 가깝지 않으면 입력창 안에 남음 (320ms EASE_OUT_QUINT) | EV:15824-15856, CA:10031-10033 |

### 2.3 attachLayout 안의 추가 버튼들 (첨부 칸 왼쪽, 44×44씩)

attachLayout 전체는 글을 입력하면 alpha 0 + scaleX 0.5 로 100ms 동안 접히고(GONE), 지우면 다시 펴짐 (EV:8262-8324, EV:8674-8742). pivotX = 오른쪽 끝 (EV:2822).

| 버튼 | 아이콘 | 보이는 조건 | 누르면 | 근거 |
|---|---|---|---|---|
| **알림/무음(종)** `notifyButton` | `input_notify_on`(28) + 사선 `CrossOutDrawable`(무음일 때 줄 그음) | 채널 관리자(작성 권한, 메가그룹 아님) + 예약 메시지 없음 | 무음 토글, `silent_<dialog>` 저장, UndoView "알림 켬/끔", 힌트 변경(Broadcast↔Silent Broadcast) | EV:2830-2861, EV:11238-11294 |
| **봇 버튼** `botButton` | 봇 키보드 있음: `input_bot2`; 명령만(메뉴 버튼 없음): `input_bot1` | 봇 명령/빠른답장/봇 키보드 있고, 메뉴 버튼(§2.8) 안 쓰는 경우. 영구 봇 키보드가 열려 있으면 숨김 | 봇 키보드 있음: 키보드 패널 토글. 아니면 입력칸에 "/" 넣고 키보드 열기 | EV:3936-3986, EV:11492-11526 |
| **선물** `giftButton` | `msg_input_gift`(24) | 1:1 사용자(봇·고객센터 아님), 결제 가능, 그리고 (상대가 프리미엄 아님 + 서버 플래그 + 아직 안 누름) 또는 상대 생일 오늘 또는 `display_gifts_button` | 선물 시트 열기, "다시 보이지 않기" 저장 | EV:3788-3849, EV:11130-11179 |
| **제안(유료 게시 제안)** `suggestButton` | `input_suggest_paid_24`(벡터 24) | 채널 DM(MonoForum) 채팅 | `delegate.didPressSuggestionButton()` | EV:3851-3934, CA:8158 |
| **예약 메시지** `scheduledButton` | `input_calendar1`(달력, `glass_defaultIcon`) + `input_calendar2`(빨간 점, `chat_recordedVoiceDot`) 겹침 | 이 대화에 예약 메시지가 있고, 예약 모드 아님, 녹음 중 아님, 글 입력 중 아님 | 예약 메시지 화면 열기 | EV:3738-3778, EV:11238-11316 |

- 예약 버튼은 attachLayout 밖(메시지 영역)에 있지만 `translationX = −44dp − (gift 보임?44) − (bot 보임?44)` 로 그 왼쪽에 붙는다 (EV:3758-3763). 나타남/사라짐 180ms, scale 0.1↔1 (EV:11299-11315).
- 예약 버튼이 보이면 알림(종) 버튼은 숨김 (EV:11263-11293, EV:8710-8712).

### 2.4 보내기 ⇄ 마이크 전환 (`checkSendButton`, EV:8028-8870)

보내기 버튼이 보이는 조건 (EV:8227):
`트림한 글 길이 > 0` 또는 `forceShowSendButton`(전달 대기 등) 또는 리치 초안 또는 녹음 미리듣기 있음 또는 슬로우모드 업로드 중(`slowModeTimer == MAX`) 또는 봇 스트리밍 중.

| 전환 | 애니메이션 | 근거 |
|---|---|---|
| 마이크 → 보내기 | 마이크: scale 1→0.1, alpha →0 / 보내기: scale 0.1→1, alpha 0→1, **220ms EASE_OUT_QUINT** | EV:8326-8394, EV:10449-10467 |
| 보내기 아이콘 등장 | 아이콘이 (−24dp, +24dp)에서 날아오며 scale 0.35→1, 60°→0° 회전, 320ms EASE_OUT_QUINT | EV:15378-15382, EV:15428-15439 |
| 보내기 → 마이크 | 마이크 scale→1 alpha→1, 보내기 scale→0.1 alpha→0, **150ms** | EV:8744-8803 |
| 첨부류 | 100ms (위 2.2/2.3) | EV:8299, EV:8721 |

- 캡션 모드(사진 캡션 등 `getCaption()!=null`)에서는 보내기 대신 **봇 취소 버튼**(`cancelBotButton`, `CloseProgressDrawable2`, 색 `chat_messagePanelCancelInlineBot`)이 나온다 — 인라인 봇 `@bot 질의` 입력 중. 누르면 첫 공백 뒤를 지움 (EV:3513-3537, EV:8351-8361).
- 슬로우모드 대기 중이면 보내기/마이크 대신 타이머 버튼 (§7).
- 스티커/GIF 탭이 열린 이모지 패널 + 빈 칸이면 마이크 대신 **패널 펼침 버튼**(§2.7) (EV:8481-8653).

### 2.5 마이크 ⇄ 영상메시지(동그라미) 토글

| 동작 | 결과 | 근거 |
|---|---|---|
| 짧게 탭 (손 뗌이 **150ms** 안) | 음성↔영상 모드 토글, 햅틱 KEYBOARD_TAP, Lottie `voice_and_video` 전환(음성→영상 프레임 30→60, 영상→음성 0→30), 힌트 "Hold to record audio. Tap to switch to video." 표시 | EV:3117-3123, EV:3168-3177, AIV:63-83, CA:2159-2162, CA:13550-13574 |
| 길게 누름 (150ms 경과) | 녹음 시작 (§5) | EV:3117-3120, `recordAudioVideoRunnable` |
| 카메라 녹화 불가(설정 inappCamera 꺼짐·채널 비관리자) | 토글 없음, 누르면 바로 음성 녹음 | EV:3121-3122, EV:6845-6869 |
| 모드 저장 | `currentModeVideo` / 채널은 `currentModeVideoChannel` (채널 기본=영상) | EV:6237, EV:6876 |
| 한쪽만 허용 | 허용 안 되는 쪽으로 못 바꾸고 미디어 금지 안내 | EV:3170-3175, EV:6879-6888 |
| 영상 아이콘 | Lottie 같은 파일의 영상 프레임; 금지 시 `input_video` 28dp | EV:3488-3500 |

### 2.6 수정 완료 버튼 (`doneButton`, 체크)

| 항목 | 값 | 근거 |
|---|---|---|
| 아이콘 | `input_done` (28×28) | EV:3993 |
| 형태 | 보내기와 같은 38dp 파란 원 + 흰 체크 (`SendButton`, new design) | EV:3993-4003, EV:15392-15402 |
| 위치 | textFieldContainer 44×44 RIGHT|BOTTOM (보내기 칸과 같은 자리) | EV:4008 |
| 등장 | alpha 0→1, scale 0.1→1, 150ms DEFAULT | EV:10129-10133 |
| 비활성 | `!doneButtonEnabled`면 inactive 아이콘(색 `glass_defaultIcon`, alpha 0xB4) | EV:4000-4002, EV:15671 |
| 저장 중 | 원 안 흰 원호 무한 스피너(반지름 8.66dp, 두께 2dp), 아이콘 0.6배 | EV:6466-6480, EV:15497-15520 |
| 길게 누름 | 사진/영상/GIF 캡션 수정이면 미리보기 + "Caption Above / Below" 토글 | EV:10070-10127 |
| 수정 중 숨기는 것 | 보내기, 슬로우모드, 봇취소, 마이크, attachLayout, 클립, 예약, **sendButtonContainer 전체** | EV:10192-10205 |

### 2.7 스티커 패널 펼침 버튼 (`expandStickersButton`)

- 이모지 패널이 스티커 탭(또는 이모지 검색)일 때, 빈 입력칸이면 마이크 자리에 등장 (EV:8481, EV:8558-8608).
- 아이콘 `AnimatedArrowDrawable`(위/아래 화살표), 색 `glass_defaultIcon`, 리플 20dp 원 (EV:4040-4046).
- 누르면 패널을 화면 위까지 펼침/접음 + 검색칸 표시 (EV:4048-4071).
- 전환 시간: 키보드 애니 시간(`AdjustPanLayoutHelper.keyboardDuration`) (EV:8586).

### 2.8 봇 메뉴 버튼 (`botCommandsMenuButton`, "Menu")

- 봇이 메뉴 버튼(명령 목록 또는 웹앱)을 가진 1:1 봇 채팅에서, 이모지 버튼 자리 **왼쪽**에 파란 알약 (EV:4515-4551, EV:11530-11540).
- 크기 높이 32dp, 펼침 폭 40dp + 글자폭 + 4dp, 반지름 16dp, 배경 `chat_messagePanelVoiceBackground`, 글자 15dp bold 색 `chat_messagePanelVoiceDuration`, 글 "Menu"(`BotsMenuTitle`) 또는 웹앱 제목. margin 8,6,8,6 (EV:4549, BMV:83-224).
- 입력칸이 비고 키보드/패널이 닫혀 있을 때만 글자까지 펼침, 아니면 아이콘만 (EV:4695-4707).
- 명령 메뉴: 아래에서 올라오는 목록, 4.3개 높이(36dp/행) (EV:5303-5343). 탭=전송, 길게=입력칸에 "/cmd ".

### 2.9 "보내는 사람" 아바타 (`senderSelectView`)

- 그룹/채널에서 다른 신분으로 보낼 수 있을 때, 입력창 왼쪽 36×36 아바타, margin 4.66,4,4.66,4 (EV:4512, EV:11326-11349).
- 보이면 이모지 버튼·입력칸이 오른쪽으로 밀림(애니메이션, EV:11369-11376). 누르면 신분 선택 팝업.

### 2.10 기타

| 버튼 | 내용 | 근거 |
|---|---|---|
| 리치 초안 삭제 | `menu_delete_old`, 이모지 자리, 리치 초안 있을 때만 | EV:2792-2813 |
| AI 편집 버튼 | 왼쪽 위, 3줄 이상일 때, 리플 원 16dp | EV:2885-2950 |
| 전체 편집기 버튼 | `iv_fullscreen`, 오른쪽 위, 3줄 이상 + 리치 편집기 서버 허용 | EV:2952-2964, EV:6189-6205 |
| 글자 수 카운터 | 수정 중 남은 글자 ≤ 100이면 오른쪽 아래(보내기 위)에 15dp bold 숫자, 색 `windowBackgroundWhiteGrayText`, 0 미만이면 `text_RedRegular` | EV:3724-3736, EV:6064 |

---

## 3. 힌트(placeholder) 문구

### 3.1 결정 순서 (`updateFieldHint`, EV:6905-7011) — 위에서 먼저 맞는 것

| # | 조건 | 키 | 영어 | 근거 |
|---|---|---|---|---|
| 0 | 외부에서 override 지정 | (호출자) | — | EV:6909-6913 |
| 1 | 텍스트 전송 금지(수정 중 아님) | `PlainTextRestrictedHint` + 앞에 자물쇠 아이콘 `msg_mini_lock3` | "Text not allowed" (입력칸 비활성) | EV:6914-6921 |
| 2 | 환영 메시지 편집 모드 | `WelcomeMessageEnter` | "Add a message" | EV:6937-6938 |
| 3 | 빠른답장: 인사/부재/일반 | `BusinessGreetingEnter` / `BusinessAwayEnter` / `BusinessRepliesEnter` | "Add a Greeting" / "Add Away Message" / "Add Quick Reply" | EV:6939-6946 |
| 4 | 구독자 게시 제안 모드 | `SuggestPostForStars` / `SuggestPostForFree` | "Message for ⭐️%s" / "Message" | EV:6947-6954 |
| 5 | 비즈니스 링크 편집 | `BusinessLinksEnter` | "Add Preset Message" | EV:6955-6956 |
| 6 | 답장 대상 메시지의 봇 키보드 placeholder | (봇이 준 글) | — | EV:6957-6958 |
| 7 | 메시지 수정 중 | `Caption` (캡션 수정) / `TypeMessage` | "Caption" / "Message" | EV:6959-6960 |
| 8 | 유료 메시지(별) | `TypeMessageForStars` | "Message for ⭐️%s" (별 개수×메시지 수) | EV:6961-6965 |
| 9 | 봇 키보드가 열려 있고 placeholder 있음 | (봇이 준 글) | — | EV:6966-6967 |
| 10 | 포럼 "메시지로 보기" 모드 | `TypeMessageIn` | "Message in %1$s" (토픽 제목), 없으면 "Message" | EV:6968-6978 |
| 11 | 그룹에서 그룹 자신으로 익명 발신 | `SendAnonymously` | "Send anonymously" | EV:6988-6989 |
| 12 | 스레드 봇(쓰레드 관리 불가) | `SendBotNoThread` | "Off-thread message" | EV:6992-6993 |
| 13 | 댓글/스레드 화면 | `Comment` / `Reply` | "Comment" / "Reply" | EV:6994-6999 |
| 14 | 채널(관리자) 무음 | `ChannelSilentBroadcast` | "Silent Broadcast" | EV:7000-7002 |
| 15 | 채널(관리자) | `ChannelBroadcast` | "Broadcast" | EV:7003-7004 |
| 16 | 기본 | `TypeMessage` | **"Message"** | EV:7006-7007 |

힌트 바뀜은 `setHintText(text, animated)` — 애니메이션 있는 교체(EditTextCaption 내부).

### 3.2 입력창 대신 나오는 문구 (입력 불가 상태, CA)

| 상황 | 키 | 영어 | 근거 |
|---|---|---|---|
| 그룹 전체 쓰기 금지 | `GlobalSendMessageRestricted` | "Writing messages isn't allowed in this group." | CA:19528 |
| 부스트로 풀 수 있음 | `BoostingBoostToSendMessages` (파란 bold, 부스트 아이콘 14dp) | — | CA:19503-19526 |
| 나만 영구 제한 | `SendMessageRestrictedForever` | "The admins of this group have restricted you from writing here." | CA:19531 |
| 나만 기한 제한 | `SendMessageRestricted` | "The admins of this group have restricted you from writing here until %1$s" | CA:19533 |

이 문구는 `bottomOverlay`(44dp 높이, 좌우 7dp, 알약 자리)에 14dp, 최대 2줄, 가운데, 색 `chat_secretChatStatusText`, 좌우 padding 24dp로 나온다 (CA:8402-8412).

### 3.3 제한 안내 (버튼 누름 시)

- 텍스트 금지 칸 터치 / 이모지 금지 버튼: Bulletin "The admins of this group only allow to send %s." (`SendPlainTextRestrictionHint`, 아이콘 `R.raw.passcode_lock_close`) (EV:4588-4596, EV:5465-5474).

### 3.4 토픽 닫힘 등 (하단 버튼 자리 문구, CA:28560-28760)

| 상황 | 키 | 영어 |
|---|---|---|
| 토픽 닫힘(관리 불가) | `TopicClosedByAdmin` (자물쇠 아이콘) | "The topic is closed" |
| 포럼에서 토픽 밖 | `ForumReplyToMessagesInTopic` | "Swipe left on a message to reply" |
| 탈퇴한 그룹 | `DeleteThisGroup` | "Delete this group" |
| 삭제된 상대 | `DeleteThisChat` | "Delete this chat" |
| 차단한 사용자/봇 | `Unblock` / `BotUnblockNoCaps` | "Unblock" / "Restart" |
| 봇 첫 대화 | `BotStart` | "START" |

---

## 4. 보내기 버튼 길게 누르기 메뉴

`onSendLongClick` (EV:4836-5215).

**메뉴 자체가 안 뜨는 경우**: 예약 모드, 빠른답장 모드, 일회성(ephemeral) 메시지 모드 (EV:4837-4839).

### 4.1 기본(새) 방식: 메시지 미리보기 + 메뉴 (`MessageSendPreview`, EV:4972-5214)

화면이 어두워지고 보낼 메시지가 **말풍선 미리보기**로 떠오르며, 그 아래(보내기 버튼 옆)에 메뉴가 붙는다. 1:1·그룹(`dialog_id >= 0`)에서는 메시지 **효과(이모지) 선택기**도 나온다 (EV:5117-5120). 햅틱 KEYBOARD_TAP (EV:5210-5212). 미리보기 안의 보내기 버튼으로 바로 보낼 수 있다.

| 순서 | 항목 | 아이콘 | 키 / 영어 | 보이는 조건 | 근거 |
|---|---|---|---|---|---|
| 1 | 예약 / 알림 | `msg_calendar2` | `ScheduleMessage` "Schedule message" — 나에게(Saved)면 `SetReminder` "Set a reminder" | `parentFragment.canScheduleMessage()` | EV:5127-5139 |
| 2 | 온라인 되면 보내기 | `msg_online` | `SendWhenOnline` "Send When Online" | 1번이 있고, 나 아님, 1:1(`dialog_id > 0`), 상대가 봇 아님, 상대 상태가 **정확한 마지막 접속 시각**일 때만(온라인/최근/지난주/지난달/비공개면 숨김) | EV:5141-5150, EV:5198-5205 |
| 3 | 제안과 함께 보내기 | `input_suggest_paid_24` | `PostSuggestionsSendWithOffer` "Send with Offer" | 채널 DM(MonoForum) | EV:5153-5164 |
| 4 | 소리 없이 보내기 | `input_notify_off` | `SendWithoutSound` "Send without sound" | 나 아님, 그리고 슬로우모드 대기 중 아님 | EV:5124-5126, EV:5183-5196 |

- "Send When Online" = 예약 시각 `0x7FFFFFFE` 로 보냄 (EV:5143).
- 예약: 날짜/시간 선택 다이얼로그 → 반복 주기까지 지원 (EV:5129-5138).

### 4.2 예전 방식 팝업 (스토리 화면, 또는 글 없이 **전달만** 대기 중일 때)

EV:4841-4970. 같은 항목·같은 순서(예약/알림 → Send When Online → Send without sound), 항목 높이 44dp, 최소 폭 196dp, 선택 리플 `dialogButtonSelector`, 뒤 어둡게(`dimBehind`). 위치: 버튼 위 2dp(키보드 열림+입력창이 크면 버튼 아래), 오른쪽 끝을 버튼 오른쪽 + 8dp에 맞춤 (EV:4955-4962). 음성 1회 재생 모드면 예약 항목 숨김 (EV:4940-4942).

### 4.3 슬로우모드 버튼 길게 누르기

글이 있을 때만 같은 메뉴 (EV:3615-3620).

---

## 5. 음성/영상 녹음 UI

### 5.1 흐름 요약

```
[마이크 누름] --150ms--> 녹음 시작(진입 애니)
   ├─ 손가락 왼쪽으로 밀기 → "Slide to cancel" 이 따라 움직임, 끝까지(진행 0) 밀면 취소
   ├─ 손가락 위로 57dp 밀기 → 잠금(lock) → 손 떼도 계속 녹음
   │      ├─ 큰 원(이제 '보내기' 아이콘) 탭 → 전송
   │      ├─ 잠금 아이콘이 '일시정지'로 바뀜 → 탭 → 미리듣기 패널(§5.6)
   │      └─ "CANCEL" 글자 탭 → 취소
   └─ 손 떼기: 밀기 진행 < 0.45 → 취소, 아니면 → 즉시 전송
```

### 5.2 터치 규칙 (audioVideoButtonContainer.onTouchEvent, EV:3051-3277)

| 항목 | 값 | 근거 |
|---|---|---|
| 녹음 시작 지연 | 150ms (영상 녹화 가능할 때). 불가면 즉시 | EV:3117-3123 |
| 취소 거리 `distCanMove` | `min(화면폭 × 0.35, 140dp)` | EV:3239-3245 |
| 밀기 진행 | `1 + dx / distCanMove`, 0..1로 자름 → slide text·원 위치에 반영 | EV:3247-3260 |
| 밀어서 취소 | 진행이 **0** 되면 즉시 취소 | EV:3262-3273 |
| 손 뗐을 때 | 진행 < **0.45** 이면 취소, 아니면 전송 | EV:3152-3167, EV:3178-3223 |
| ACTION_CANCEL 중 | 진행 < 0.7 이면 취소, 아니면 잠금으로 | EV:3126-3143 |
| 잠금 거리 | 시작점보다 **57dp** 위 (진행 < 0.7이면 잠금 불가) | EV:2166-2186 |
| 잠금 애니 | 햅틱, lock 위치 100ms 지연 후 350ms, snap 250ms EASE_OUT_QUINT, slideToCancel→1 200ms, slide text가 "CANCEL"로 바뀜 | EV:4717-4740 |
| 잠금 상태에서 큰 원 누름(DOWN) | 전송 (`stopRecording(1)`, 예약 모드면 날짜 선택) | EV:3054-3107 |
| 전송 후 | 200ms 뒤(손 뗌 전송은 500ms) 보내기 상태로 복귀 | EV:3101-3104, EV:3219-3222 |
| 너무 짧은 녹음 | `audioRecordTooShort` → 빠른 종료 애니(150ms) | EV:13795-13798, EV:9185-9247 |
| 영상 최대 길이 | 59.5초에 자동 정지 | EV:14576-14583 |
| 녹음 중 | 화면 꺼짐 방지 wakelock, 화면 회전 잠금 | EV:8964-8973 |
| "녹음 중" 상태 전송 | 5초마다 typing(음성 1 / 영상 7) | EV:14585-14588 |

### 5.3 녹음 패널(입력칸 자리, `recordPanel`, 44dp, EV:9854-9880)

진입 애니 150ms(DecelerateInterpolator), 큰 원 300ms (EV:9029-9139):
- 이모지 버튼 scale/alpha → 0, 입력칸 alpha 0 + 오른쪽 20dp 이동, attach/예약 오른쪽 30dp 이동 + alpha 0, 마이크 칸 alpha 0 (큰 원이 대신).

| 요소 | 값 | 근거 |
|---|---|---|
| 빨간 점 `RecordDot` | 28×28 칸, 원 반지름 **5dp**, 색 `chat_recordedVoiceDot`; 600ms마다 alpha 1→0→1 깜빡임(주기 1.2초); 진입 시 scale 0→1 | EV:977-1117, EV:9876 |
| 점 위치 | recordTimeContainer paddingLeft 13dp → 점 → 6dp → 타이머 | EV:9873-9877 |
| 타이머 `TimerView` | 15dp **bold**, 색 `chat_recordTime`, 형식 `m:ss,d` (예 `0:07,4` — 1/10초 한 자리), 1시간 넘으면 `h:mm:ss,d`. 바뀐 자리만 위아래로 15dp 슬라이드 | EV:14501-14600, AU:1051-1066 |
| 밀어서 취소 글 | `SlideToCancel2` **"Slide to cancel"**, 15dp(작은 화면 ≤320dp는 13dp), 색 `chat_recordTime`; 왼쪽에 "<" 화살표(선 1.6dp, 4×10dp) | EV:14312-14336, EV:14377-14390 |
| 글 위치 | slideText left margin 45dp, 가운데 정렬 + 5dp + 16dp | EV:9869, EV:14430-14434 |
| 글 흔들림 | 진행 > 0.8이면 ±6dp를 3dp/250ms 속도로 좌우 왕복 | EV:14409-14425 |
| 잠금 후 | "Slide to cancel" 이 사라지고 **"CANCEL"** (`Cancel` 대문자) 15dp **bold**, 색 `chat_recordVoiceCancel`, 누를 수 있음(사방 16dp 확장, 리플 원 60dp `recordVoiceCancel` 10%) | EV:14331, EV:14338-14345, EV:14454-14476 |

### 5.4 큰 원 (`RecordCircle`, 화면 전체폭, 높이 194dp, 화면 아래 정렬)

| 항목 | 값 | 근거 |
|---|---|---|
| 원 반지름 | **41dp**(지름 82dp) + 30dp × 음량 | EV:2032-2033, EV:2254 |
| 중심 | x = 뷰 오른쪽 − 26dp (+ 밀기 시 왼쪽으로 `distance×(1−진행)`), y = 위에서 170dp | EV:2211-2222, EV:2195-2199 |
| 색 | `chat_messagePanelVoiceBackground` | EV:2300-2302, EV:2519-2522 |
| 물결(blob) 2겹 | 작은 것 반지름 47→(47+15·max)dp, alpha 0.15 / 큰 것 50→(50+12·max)dp, alpha 0.30 | EV:2061-2067, EV:2341-2378, WaveDrawable:32-33 |
| 아이콘 | 녹음 중 `input_mic_pressed`/`input_video_pressed` 24dp 칸, 잠금 후 `attach_send`(54dp 원본) — 전부 색 `chat_messagePanelVoicePressed`(흰색). 마이크→보내기 아이콘 교차 150ms | EV:2077-2095, EV:2308-2324 |
| 진입 scale 곡선 | 0→0.5 구간 0→1, 0.5→0.75 1→0.9, 0.75→1 0.9→1 (살짝 튐) | EV:2224-2232 |
| 밀기 중 크기 | 0.7 + 0.3 × 진행 | EV:2248-2253 |

⚠ 위치 차이: 원 중심은 "뷰(화면) 오른쪽 − 26dp" 인데 입력 알약 안의 마이크 원 중심은 화면 오른쪽 − 29dp(§1.7). 3dp 어긋남이 코드 그대로다(애매; 똑같이 할지 맞출지 결정 필요).

### 5.5 잠금(lock) 알약 (`ControlsView`, 높이 194+44+12 = 250dp)

| 항목 | 값 | 근거 |
|---|---|---|
| 모양 | 폭 36dp, 높이 36dp(+ 위로 끌수록 최대 50dp), 반지름 18dp 유리 알약 | EV:1425-1443, EV:1573-1588, EV:1735-1751 |
| 위치 | x 중심 = 오른쪽 − 26dp, y = 60dp 부근에서 끄는 만큼 위로(최대 57dp) | EV:1414-1441 |
| 배경 | glass(`chat_messagePanelVoiceLockBackground` 기반, padding 3dp) / 유리 없으면 흰 원 + `lock_round_shadow` | EV:1575-1588 |
| 자물쇠 | 고리: 8×8dp 반원 호 + 세로선, 두께 1.7dp; 몸통 12×12dp(+2dp) 반지름 3dp; 색 `glass_defaultIcon` | EV:1257-1259, EV:1598-1664, EV:1787-1788 |
| 끌 때 | 자물쇠가 9° 기울었다가 바로 섬, 고리 위아래로 흔들림 | EV:1433, EV:1441 |
| 잠금 후 | 자물쇠 몸통이 **일시정지(두 막대)** 로 변형, 탭하면 일시정지 | EV:1645-1661, EV:1825-1873 |
| 1회 재생 버튼 | (가능한 대화) 잠금 알약 위 12dp에 36dp 유리 알약 + 숫자 "1" 아이콘; 탭 = 한 번만 재생 토글 + 힌트 | EV:1688-1722, EV:1876-1887 |
| 첫 사용 툴팁 | `SlideUpToLock` "Slide up to lock recording", 14dp, 배경 `chat_gifSaveHintBackground` 반지름 5dp, 글 `chat_gifSaveHintText`, 위 화살표(흰 선 1.5dp); 3회까지 | EV:1263-1267, EV:1282-1287, EV:1445-1507 |
| 일시정지 힌트 | `VoicePauseHint` "Pause to trim or replay" (4회까지) | EV:1289-1309 |

### 5.6 녹음 미리듣기 패널 (`recordedAudioPanel`, 44dp, 입력칸 자리)

일시정지하면 큰 원이 **입력칸 막대로 변형**(580ms 음성 / 490ms 영상)하며 이 패널이 된다 (EV:9390-9410 부근 `transformToSeekbar`).

| 요소 | 값 | 근거 |
|---|---|---|
| 삭제(휴지통) | 44×44 맨 왼쪽, Lottie `chat_audio_record_delete_2` 28×28, 리플 20dp 원 → 녹음 지우고 원래 입력창으로 | EV:4093-4106, EV:4153-4179 |
| 재생 막대 `RecordedAudioPlayerView` | 높이 32dp, 왼쪽 44dp·오른쪽 4dp margin, 세로 가운데 | EV:4147-4148 |
| 막대 배경 | `chat_recordedVoiceBackground`, 반지름 8dp; 잘라낸 바깥은 `chat_recordedVoiceDarkerBackground` | RAP:225-242 |
| 파형 | 막대 폭 2dp, 간격 3dp, 높이 2~12dp, 색 `chat_recordedVoiceProgress`(안 재생 부분 30%) / 재생된 부분 `chat_recordedVoiceProgressInner` | RAP:155-176, RAP:245-275 |
| 트림 손잡이 | 양끝 세로 1.67×10.67dp, 끌어서 앞뒤 자르기(최소 30dp 폭) | RAP:279-286, RAP:388-394 |
| 재생 배지 | 가운데 20dp 높이 알약(darker 색): 재생/일시정지 12dp + 길이 12dp bold(`chat_recordedVoiceProgressInner`); 좁으면 아이콘만 24dp | RAP:288-322 |
| 영상 미리보기 | `VideoTimelineView` 좌 56dp/우 8dp margin, 둥근 프레임 | EV:4108-4141 |
| 보내기 | 오른쪽의 보통 보내기 버튼(38dp 파란 원) — `audioToSend != null` 이라 보내기 상태 | EV:8227 |
| 잘라낸 뒤 이어 녹음 | "Trim to selected range?" (`RecordingTrimTitle`) 확인 | EV:1852-1869 |
| 이모지 버튼 | 미리듣기 동안 숨김(alpha/scale 0) | EV:13163-13168 |

---

## 6. 입력창 위 패널 (답장 / 수정 / 전달 / 링크 미리보기)

`chatActivityEnterTopView`, 높이 **48dp**, 입력창 위에 붙고 **같은 유리 알약 안**에 들어간다 (알약이 48dp 커짐) (CA:8160-8195, EV:6372-6382, EV:15917-15927).
- 나타남/사라짐: 알약 높이와 같이 `ChatListItemAnimator.DEFAULT` 로 아래에서 위로 (EV:15868, EV:15902-15913).
- 화면이 너무 낮으면(72dp + 액션바 미만) 패널 숨김 (EV:6549-6565).
- 보일 때 textFieldContainer topMargin = 48 + 9dp (EV:6571-6582).

### 6.1 배치 (`ChatReplyContainer.Layout`, RC:116-168)

```
[icon 52×46] [이름 14dp bold, y=6, h18      ] [닫기 52×46]
             [내용 14dp,      y=24, h18     ]
             (썸네일 있으면 34×34 r6 at x52,y6)
```

| 요소 | 값 | 근거 |
|---|---|---|
| 왼쪽 아이콘 칸 | 52×46, TOP|LEFT, 색 `chat_replyPanelIcons` | RC:120-122, RC:180 |
| 이름 줄 | x 52dp, y 6dp, 높이 18, **14dp bold**, 색 `chat_replyPanelName` | RC:124-127, RC:181 |
| 내용 줄 | x 52dp, y 24dp, 높이 18, 14dp, 색 `glass_defaultText`, 링크 `chat_messageLinkIn` | RC:129-132, RC:182-183 |
| 안내 줄(번갈아) | "Tap here for reply options" / "Tap here for forwarding options", 14dp, `glass_defaultText` | RC:134-138, CA:15741 |
| 미디어 썸네일 | 34×34, 반지름 6dp, x 52 y 6 (스포일러면 반짝이 효과) | RC:140-167 |
| 닫기(X) | `input_clear` 28×28, 색 `glass_defaultIcon`, 52×46 RIGHT|TOP (y 0.5dp), 리플 **원 19dp** | CA:8266-8271 |
| 답장 영역 오른쪽 margin | 52dp (닫기 자리) | CA:8202 |
| 내용 교체 애니 | 새 줄이 20dp 아래에서 올라오고 이전 줄은 위로 20dp 빠짐 | RC:66, RC:83 |

### 6.2 종류별 아이콘·제목

| 종류 | 아이콘 | 제목 | 근거 |
|---|---|---|---|
| 답장(옵션 가능) | `filled_reply_settings` | `ReplyTo` "Reply to %s" (이름) | CA:15719-15734 |
| 답장(비밀 채팅·빠른답장 등) | `ic_ab_reply` | 위와 같음 | CA:15718-15719 |
| 인용 답장 | `filled_reply_quote` | `ReplyToQuote` "Reply to quote by %s" | CA:15714-15716 |
| 전달 | `filled_forward_settings` | "N messages"류 복수형(`PreviewForward…`), 내용 "From %s" (`ForwardingFromNames`) | CA:15831, CA:15908-15985 |
| 링크 미리보기 | `filled_link` | `LinkPreview` "Link preview" / 불러오는 중 `GettingLinkInfo` "Getting Link Info..." | CA:16002, CA:16012-16020 |
| 수정 | `nav_edit_attach`(미디어 바꿀 수 있음) / `group_edit` | `EditMessage` "Edit Message" / `EditCaption` "Edit Caption"; 내용은 원문(150자) 또는 "Tap to edit media"/"Tap to add media" | CA:15517-15537 |
| 게시 제안 | `filled_paid_suggest_24` | `SuggestAPostBelow` | CA:16059 |

### 6.3 미디어 수정 모드의 두 버튼 (`EditView`)

사진/영상 수정 때 패널이 두 개의 알약 버튼("Edit"·"Replace …")으로 바뀜: 각 버튼 padding 좌우 12dp, 아이콘 24dp(`msg_photoeditor`/`msg_replace`) + 10dp 간격 + 14dp bold 글, 색 `chat_replyPanelName`, 배경 = 같은 색의 알파 0x19 알약(반지름 19dp, 위아래 3dp inset, 첫 버튼 왼쪽 4dp inset). 첫 버튼 글 최대폭 116dp (CA:8295-8364).

### 6.4 수정(편집) 모드 요약

- 위 패널 = "Edit Message" + 원문, 입력칸에 원문(서식 유지) 채우고 키보드 열기 (EV:10135-10181).
- 보내기 칸 전체 숨기고 **체크 버튼**(§2.6)만, 첨부·마이크·예약 숨김 (EV:10192-10205).
- 힌트 "Message"/"Caption" (EV:6959-6960). 남은 글자 ≤100이면 카운터 (§2.10).
- 끝나면 수정 전 초안 복원 (EV:10282-10289).

---

## 7. 슬로우모드 · 제한 · 채널 비회원 하단 버튼

### 7.1 슬로우모드 타이머 (`slowModeButton`, EV:492-576, EV:3596-3620, EV:6324-6370)

| 항목 | 값 | 근거 |
|---|---|---|
| 자리 | 보내기 칸 자리, 74×44, RIGHT | EV:3606 |
| 글 | 남은 시간 `m:ss` (예 `0:42`), **16sp**, 오른쪽 정렬, padding 좌우 14dp, 색 `glass_defaultIcon` | EV:3597-3605, EV:6359, AU:4073-4080 |
| 갱신 | 100ms마다 | EV:6363 |
| 보이는 조건 | `slowModeTimer > 0` 이고 업로드 중 아님, 슬로우모드 무시(부스터) 아님 — 이때 마이크·보내기·첨부 모두 숨김 (220ms) | EV:8038-8226 |
| 텍스트 입력칸 오른쪽 padding | 16dp(프리미엄 모드 26dp) | EV:8872-8878 |
| 탭 | 힌트 `SlowModeHint` "Slow Mode is enabled. You can send\nyour next message in %1$s" (또는 부스트로 제한 풀기 시트) | EV:3607-3614, CA:13589-13590, CA:showSlowModeHint |
| 부스트로 풀 수 있는 그룹 | 보라 그라디언트 알약(`#7593FF→#A472FF`) 26dp 높이 + 흰 글자 0.8배 + 작은 X | EV:546-575 |
| 업로드 중(`slowModeTimer == MAX`) | 보내기 버튼이 보이되 inactive(아이콘 `glass_defaultIcon` 70%) | EV:3550-3553, EV:8233-8237 |
| 여러 메시지 한 번에 | 보내기 시 경고 `SlowmodeSendError` / `SlowmodeSendErrorTooLong` | EV:7494-7497 |

### 7.2 채널/그룹 비회원·뮤트 하단 버튼 (`bottomChannelButtonsLayout`)

입력창 대신 같은 자리에 **유리 알약 버튼**이 나온다 (CA:8415-8491, CBL).

| 항목 | 값 | 근거 |
|---|---|---|
| 레이아웃 높이 | 56dp, 아래 margin −6dp(44dp 알약과 세로 중심 맞춤) | CA:8491 |
| 가운데 알약 | 높이 44, 반지름 22dp, 유리(입력창과 같은 색 공급자) | CBL:84-86, CBL:157-162 |
| 글 | 15dp **bold**, 가운데 | UCT:55-56 |
| Join 류 | **채운 파란 알약**: 가운데 영역을 좌우 10dp·위아래 9dp 안쪽 = 38dp 높이, 반지름 19dp, 색 `featuredStickers_addButton`; 글 색 `featuredStickers_buttonText`(흰) | CBL:433-445, CA:8424, CA:28920-28922, CA:28660-28667 |
| Mute/Unmute 류 | 유리 알약 + 글 색 `glass_defaultText` | CA:28920 |
| 글 바뀜 | 위/아래로 18dp 슬라이드 교체 | UCT:59-67, UCT:207-224 |
| 양옆 원형 버튼 | 왼쪽 검색(`msg_search`), 오른쪽 선물/DM/정보 — 각 44dp + 10dp 간격, 버튼 수만큼 가운데 알약이 줄어듦 | CBL:53-68, CBL:268-330 |

| 상황 | 키 | 영어 |
|---|---|---|
| 채널 가입 | `ChannelJoinNoCaps` | "Join" |
| 그룹 가입 | `GroupJoinNoCaps` | "Join" |
| 가입 신청 필요 | `ChannelJoinRequestNoCaps` / `GroupJoinRequestNoCaps` | "Apply to join channel" / "Apply to join group" |
| 신청 보냄(2분간) | `ChannelJoinRequestSentNoCaps` | "Join request sent" |
| 구독 중 채널(관리자 아님) | `ChannelMuteNoCaps` / `ChannelUnmuteNoCaps` | "Mute" / "Unmute" |

(CA:28644-28684)

---

## 8. 서식(굵게·기울임 등)

### 8.1 이모지 버튼 "서식 모드"

- 입력칸에서 글자를 **선택**하면(선택 시작 ≠ 끝) 이모지 버튼 아이콘이 연필(`msg_edit`, 24dp)로 바뀐다 (EV:13124-13134).
- 전환: 320ms EASE_OUT_QUINT; 이전 아이콘 scale 1→0.4 + 페이드 아웃, 연필 0.4→1 + 페이드 인, 같은 tint (AIV:96-141).
- 이 상태로 이모지 버튼을 누르면 서식 메뉴 토글 (EV:2756-2758, EV:13136-13157).
- 서식 모드에선 스티커 점 안 그림 (EV:2738).

### 8.2 서식 메뉴 (ItemOptions, 이모지 버튼에 붙어 **위쪽**으로, 최대 높이 280dp)

시스템 선택 툴바(잘라내기/복사/붙여넣기 등) 대신/함께 같은 항목이 들어간다. 순서 (CA:28480-28531, 호출 EV:13146-13149 `chat=true, includeLinks=true`):

| 순서 | 키 | 영어 | 미리보기 스타일 | 조건 |
|---|---|---|---|---|
| 1 | `Quote` | "Quote" | — | 채팅 |
| 2 | `Spoiler` | "Spoiler" | — | |
| 3 | `Bold` | "Bold" | 굵게 | |
| 4 | `Italic` | "Italic" | 기울임 | |
| 5 | `Mono` | "Mono" | 고정폭 | |
| 6 | `Strike` | "Strikethrough" | 취소선 | 비밀채팅이면 layer ≥ 101 |
| 7 | `Underline` | "Underline" | 밑줄 | 위와 같음 |
| 8 | `CreateLink` | "Create Link" | — | |
| 9 | `FormattedDate` | "Date" | — | 채팅이고 비밀채팅 아님 |
| 10 | `Regular` | "Regular" | — (서식 지우기) | |

같은 항목들이 글자를 길게 눌러 선택했을 때 Android 선택 툴바(⋮ 더보기)에도 추가된다.

---

## 9. 낮/밤 색 값

낮 = `TC` 기본값, 밤 = `NIGHT`(정수 → ARGB 변환). 밤 파일에 없는 키는 `Theme.fallbackKeys` → 없으면 낮 기본값을 쓴다(⚠ 밤 테마 계열/액센트 설정에 따라 바뀔 수 있음, 확인 필요).
`TELEGRAM_COLOR = 0xFF229AF0`, `TELEGRAM_COLOR_TEXT = 0xFF298ACF` (TC:14-15).

| 키 | 쓰임 | 낮 | 밤 |
|---|---|---|---|
| `chat_messagePanelBackground` | 알약 유리 색(알파 적용 전) | `0xFFFFFFFF` (TC:529) | `0xFF1E1E1F` (NIGHT:477) |
| (계산) 알약 실제 채움 | 낮: 알파 216 / 밤: ×0.85(Liquid) 또는 ×0.76 | `0xD8FFFFFF` | `0xD91E1E1F`(0.85) / `0xC21E1E1F`(0.76) |
| `chat_messagePanelText` | 입력 글자 | `0xFF000000` (TC:530) | `0xFFFFFFFF` (NIGHT:425) |
| `chat_messagePanelHint` | 힌트 | `0xFF858A84` (TC:531) | `0x64FFFFFF` (NIGHT:60) |
| `chat_messagePanelCursor` | 커서 | `0xFF54A1DB` (TC:532) | 밤 파일에 없음 → `0xFF54A1DB` |
| `chat_TextSelectionCursor` | 선택 핸들 | `0xFF419FE8` (TC:699) | `0xFF57B7ED` (NIGHT:195) |
| `chat_inTextSelectionHighlight` | 선택 영역 | `0x5062A9E3` (TC:698) | `0x5A4EB4F3` (NIGHT:15) |
| `chat_messageLinkOut` | 입력칸 링크 | `0xFF2678B6` (TC:361) | `0xFFAEDFFF` (NIGHT:278) |
| `glass_defaultIcon` | 모든 아이콘·슬로우모드 글·자물쇠 | `0x991B2227` (TC:912) | `0xA0FFFFFF` (NIGHT:527) |
| `glass_defaultText` | 답장 내용, Mute 글 | `0x991B2227` (TC:913) | `0xA0FFFFFF` (NIGHT:528) |
| `listSelector` | 버튼 리플 | `0x0F000000` (TC:129) | 밤 파일에 없음 → `0x0F000000` (⚠ 어두운 배경에서 거의 안 보임; 확인 필요) |
| `chat_messagePanelSend` | 보내기/마이크 파란 원 | `0xFF229AF0` (TC:542) | `0xFF229AF0` (NIGHT:158) |
| `chat_messagePanelVoicePressed` | 큰 원 안 아이콘 | `0xFFFFFFFF` (TC:554) | `0xFFFFFFFF` (NIGHT:32) |
| `chat_messagePanelVoiceBackground` | 큰 녹음 원·물결·Menu 알약 | `0xFF229AF0` (TC:555) | `0xFF448BCC` (NIGHT:95) |
| `chat_recordedVoiceDot` | 빨간 점, 예약 점 | `0xFFDA564D` (TC:536) | `0xFFED5D54` (NIGHT:476) |
| `chat_recordTime` | 타이머·"Slide to cancel" | `0xFF8E959B` (TC:546) | `0x78FFFFFF` (NIGHT:91) |
| `chat_recordVoiceCancel` | "CANCEL" | `0xFF3A95D4` (TC:541) | `0xFF5DA9EC` (NIGHT:498) |
| `chat_messagePanelVoiceDelete` | 휴지통 회색 | `0xFF737373` (TC:556) | `0xFFFFFFFF` (NIGHT:421) |
| `chat_recordedVoiceBackground` | 미리듣기 막대 | `0xFF5DADE8` (TC:537) | `0xFF4D9EEE` (NIGHT:398) |
| `chat_recordedVoiceDarkerBackground` | 잘린 부분·재생 배지 | `0xFF1F89DB` (TC:538) | 밤 파일에 없음 → 낮 값 |
| `chat_recordedVoiceProgress` | 파형 | `0xFFB1DEFF` (TC:539) | 없음 → 낮 값 |
| `chat_recordedVoiceProgressInner` | 재생된 파형·길이 글 | `0xFFFFFFFF` (TC:540) | 없음 → 낮 값 |
| `chat_recordedVoicePlayPause` | 재생 아이콘 | `0xFFFFFFFF` (TC:535) | 없음 → 낮 값 |
| `chat_messagePanelVoiceLockBackground` | 잠금 알약 | `0xFFFFFFFF` (TC:544) | 없음 → 낮 값(유리 공급자가 알파 적용) |
| `chat_messagePanelVoiceLockShadow` | 잠금 그림자(유리 아닐 때) | `0xFF000000` (TC:545) | 없음 |
| `chat_gifSaveHintBackground` | "Slide up to lock" 툴팁 | `0xE21F2B38` (TC:549) | 없음 → 낮 값 |
| `chat_gifSaveHintText` | 툴팁 글 | `0xFFFFFFFF` (TC:548) | 없음 |
| `chat_messagePanelCancelInlineBot` | 봇 취소 X | `0xFFADADAD` (TC:553) | `0x64FFFFFF` (NIGHT:43) |
| `chat_emojiPanelNewTrending` | 스티커 점(현재 안 쓰임) | `0xFF4DA6EA` (TC:547) | 없음 |
| `chat_replyPanelIcons` | 답장 패널 아이콘 | `0xFF229AF0` (TC:525) | `0xFF229AF0` (NIGHT:371) |
| `chat_replyPanelName` | 답장 이름, 수정 버튼 | `0xFF298ACF` (TC:527) | `0xFF62B4F9` (NIGHT:490) |
| `chat_messageLinkIn` | 답장 내용 링크 | `0xFF2678B6` (TC:360) | `0xFF79C4FC` (NIGHT:215) |
| `featuredStickers_addButton` | Join 채운 알약 | `0xFF229AF0` (TC:639) | 없음 → 낮 값 |
| `featuredStickers_buttonText` | Join 글 | `0xFFFFFFFF` (TC:643) | 없음 → 낮 값 |
| `chat_secretChatStatusText` | 제한 안내 글 | `0xFF7F7F7F` (TC:522) | `0x6EFFFFFF` (NIGHT:30) |
| `windowBackgroundWhiteGrayText` | 글자 수 카운터 | `0xFF808384` (TC:99) | `0x6EFFFFFF` (NIGHT:353) |
| `text_RedRegular` | 글자 수 초과 | `0xFFCC2929` (TC:96) | `0xFFEE686F` (NIGHT:145) |
| `dialogButtonSelector` | 예전 팝업 리플 | `0x0F000000` (TC:51) | `0x19FFFFFF` (NIGHT:456) |
| `chat_compact_inputGlassOutline` | compact 모드 외곽선 | `0x24000000` (TC:316) | `0x00000000` (NIGHT:241) |
| `chat_compact_glassShadow` | compact 그림자 | `0x14000000` (TC:313) | `0x00000000` (NIGHT:238) |
| 유리 테두리(코드 상수) | 위/아래 | `0xFFFFFFFF` / `0xFFFFFFFF` | `0x28FFFFFF` / `0x14FFFFFF` (BCP:100-107) |
| 유리 그림자(코드 상수) | | `0x20000000` | 없음 |

낮/밤 차이의 핵심: (1) 알약 = 흰 85%+흰 테두리+옅은 그림자 vs 짙은 회색 반투명+희미한 흰 테두리·그림자 없음, (2) 아이콘·보조 글은 낮 "검정 60%"(`0x991B2227`), 밤 "흰 63%"(`0xA0FFFFFF`), (3) 보내기 원은 둘 다 `#229AF0`, 녹음 큰 원은 밤에 `#448BCC`로 어두워짐.

---

## 10. 구현자가 꼭 맞춰야 할 15가지

1. 입력창은 **화면 좌우 7dp, 아래(내비바/키보드 위) 9dp** 떨어진 **유리 알약 하나**(반지름 22dp, 최소 높이 44dp)이고 위로 자란다. 예전식 전폭 흰 바·그림자 없음.
2. 유리 = `messagePanelBackground`(낮 흰 / 밤 `#1E1E1F`) 반투명(낮 알파 0xD8, 밤 0.85/0.76) + 뒤 흐림 + 위 1dp·아래 0.67dp 테두리(낮 흰색, 밤 `0x28/0x14FFFFFF`) + 낮에만 1dp 그림자 `0x20000000`. 흐림 불가 시 불투명.
3. 알약 뒤 채팅은 아래쪽 48dp 페이드(흐린 배경화면)로 사라지고, 메시지 목록 아래 padding은 알약 높이를 따라간다.
4. 모든 버튼 칸은 44×44dp. 순서: [이모지(left+2)] [입력칸 52dp부터] … [suggest/bot/gift/notify] [예약] [클립] [보내기/마이크].
5. 보내기·마이크는 알약 **안** 오른쪽 칸에 **38dp `#229AF0` 원 + 흰 아이콘**(칸 오른쪽·아래 3dp 여백). 마이크 금지면 원 없이 회색 외곽선 아이콘 + 반투명.
6. 입력칸: 18dp 글자, 위 9/아래 10dp padding, gravity bottom, 최대 6줄 후 내부 스크롤(위·아래 13dp 페이드), 커서 `#54A1DB`, 힌트 낮 `#858A84`/밤 흰 39%.
7. 글을 쓰면 마이크→보내기(220ms EASE_OUT_QUINT, scale 0.1↔1) 그리고 **클립·추가 버튼들이 접혀 사라진다**(100ms). 지우면 150ms로 마이크 복귀.
8. 마이크: **150ms 안 탭 = 음성/영상 모드 토글**(+ "Hold to record…" 힌트), 길게 = 녹음.
9. 녹음: 왼쪽 밀기 거리 = min(폭 35%, 140dp), 끝까지 밀면 취소, 손 뗄 때 진행 < 0.45 취소 / 아니면 즉시 전송, **위로 57dp = 잠금**.
10. 녹음 화면: 빨간 점 5dp(1.2초 주기 깜빡임) + 15dp bold 타이머 `m:ss,d` + "Slide to cancel"(15dp, 좌우 흔들림); 오른쪽 큰 원 82dp(+음량 최대 30dp) `#229AF0`(밤 `#448BCC`) + 물결 2겹(15%/30%).
11. 잠금 후: 자물쇠 알약이 일시정지로, 큰 원이 보내기 아이콘으로, 글은 "CANCEL"(bold, 파랑) 버튼으로. 큰 원 탭 = 전송, 일시정지 = 트림 가능한 미리듣기 패널(휴지통 + 32dp 파형 막대 + 보내기).
12. 보내기 길게 누름 = 말풍선 미리보기 + 메뉴(순서: Schedule message/Set a reminder → Send When Online(정확한 접속시각 보일 때만) → Send with Offer(채널DM) → Send without sound(나·슬로우모드 아니면)). 예약/빠른답장 모드엔 없음.
13. 답장/수정/전달/링크 패널(48dp)은 **같은 알약 안** 입력칸 위에 붙는다: 52dp 아이콘 칸, 14dp bold 파란 이름(y6) + 14dp 내용(y24), 오른쪽 52dp X. 수정 모드는 보내기 칸 대신 체크 원(같은 38dp 파란 원).
14. 힌트 우선순위 표(§3.1)를 그대로: 기본 "Message", 채널 관리자 "Broadcast"/"Silent Broadcast", 스레드 "Comment"/"Reply", 수정 캡션 "Caption", 텍스트 금지 "🔒 Text not allowed"(입력 비활성).
15. 비회원 채널/그룹은 입력창 대신 같은 자리 알약: Join은 **채운 파란 38dp 알약 + 흰 15dp bold**, 구독 중이면 유리 알약 "Mute"/"Unmute"(회색 글). 슬로우모드 대기 중엔 보내기 자리에 16sp `m:ss` 카운트다운(74dp 칸)이 뜨고 첨부·마이크가 숨는다.

### 애매하거나 확인 필요한 점

- 스티커 안 읽음 점(§2.1): 태그를 세팅하는 코드를 못 찾음 → 현재 안 보이는 것으로 판단.
- 녹음 큰 원 중심(화면 오른쪽 −26dp)과 알약 안 마이크 원 중심(−29dp)이 3dp 다름(§5.4).
- 밤 테마에 없는 키(커서, listSelector, 녹음 미리듣기 색, Join 색 등)는 낮 기본값으로 적었지만, 실제 기기의 밤 테마 액센트 계산에 따라 다를 수 있다.
- 이모지 Lottie는 32dp로 만들어 44dp 칸의 7.5dp padding(29dp 상자) 안에 그린다 — ImageView 스케일 방식상 실제 렌더 크기가 29dp인지 32dp인지 코드만으론 확정 못 함.
- "liquid glass" 굴절 셰이더는 기기·설정(LiteMode)별로 켜지고 꺼진다. 흐림+반투명만으로 근사 권장.
