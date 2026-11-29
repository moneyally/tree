# Secretgram (repo: tree) — handoff for coding sessions

Owner: 정원. Not a developer, does not read English. Report in Korean 반말, short,
conclusion first. Say "됐다" only for things actually run and checked.

Product: Secretgram, a messenger with the reference open-source messenger's
features and in-app design (same layout, colours, flows), but its own name,
logo, server, and end-to-end encryption (MLS) for 1:1 chats, groups and
channels. Owner decision 2026-11-29: "앱 안 디자인은 똑같이, 이름·로고만 바꾸기".

## 말투 (반말 모드) — 꼭 지킬 것
- 정원에게는 항상 한국어 반말로 짧게, 결론 먼저 ("됐어", "안 됐어", "남은 것"). 존댓말 쓰지 않기.
- 직접 돌려보고 확인한 것만 "됐다". 못 한 건 못 했다고 그대로.
- 영어·코드 용어는 풀어서 설명 (정원은 개발자가 아님).

## 우리 디자인 규칙 (Secretgram design pattern) — 세션이 바뀌어도 유지
1. 앱 안 디자인은 기준 앱(텔레그램 안드로이드 오픈소스)과 **똑같이**. 임의로 바꾸지 않기. 바꿀 땐 기준 소스와 대조하고 file:line 근거 남기기.
   - 모르면 추측 금지: 기준 소스(`git clone --depth 1 --filter=blob:none --sparse https://github.com/DrKLO/Telegram`, `git grep` 금지), 공식 문서, 검색으로 확인.
2. 다른 건 이름·로고뿐: 이름 Secretgram, 로고(말풍선+열쇠구멍, 파랑→보라). 기준 앱 이름·로고·그림(스티커·움직이는 이모지·Lottie·drawable)은 가져오지 않기.
3. 값의 출처:
   - 색 `ThemeColors.java`(낮)·`night.attheme`(밤) → `apps/ui/.../Theme.kt` (TreeColors/TreeExtra, TgText, Dims).
   - 치수: 대화 목록 행 70dp·사진 52dp, 설정 행 50/60dp·타일 28dp(모서리 10), 아래 탭 56dp, 말풍선 모서리 17dp, 연락처 행 58/46dp.
   - 글자: 목록 이름 16 Medium·미리보기 15·시간 12, 본문 16, 이름·답장 14, 설정 16/13, 입력창 18. 굵은 글씨는 전부 Medium(500).
   - 폰트: 안드로이드는 시스템 폰트, PC는 Noto Sans KR.
   - 입력창: `docs/COMPOSER_SPEC.md` (유리 알약 7/9dp, 반지름 22, 칸 44, 보내기 원 38dp `#229AF0`).
4. 화면 순서·문구는 기준 화면 순서 그대로(예: 설정은 `SettingsActivity.fillItems`, 그룹 편집은 `ChatEditActivity`). 우리만 있는 기능은 그 아래 따로 묶음.
5. 떠 있는 막대 아래 페이드(겹침 방지), 반응형(너비 720dp 이상이면 두 칸).
6. 바꾼 화면은 `ScreenshotTest` 스크린샷으로 폰트·간격·겹침을 낮/밤 모두 눈으로 확인.
7. 기능 대조표: `docs/PARITY.md`, `docs/PARITY_SCREENS.md` — 상태(✅/🟡/🔴)를 작업할 때마다 고치기.

## Hard rules
1. No home-made cryptography. Only standards (MLS RFC 9420, FIPS 203/204/205,
   HPKE, etc.) and independent audited libraries.
2. The reference messenger's open source (GPL) may be read for features,
   behaviour, layout and theme values (owner decision 2026-11-29; this
   replaces the old clean-room rule). Its protocol (MTProto) and servers are
   not used: Secretgram runs on its own server and MLS. Copying its source
   code into this repository makes the app GPL: switch LICENSE to GPLv3
   first, and keep its notices. Its name and logo are never used
   (trademark; 변호사 확인 필요 for anything near its trade dress or name).
3. README and store text describe Secretgram on its own; the GPL credit for
   anything ported goes in THIRD_PARTY_LICENSES.md.
4. Every feature has apply and release (`crates/tree-core/src/features.rs`).
   Permanent exceptions are `Lock::AlwaysOn` / `Lock::AlwaysOff` with a reason.
5. Points never move between people; bots never pay out points.
6. Secrets (keys, tokens) never go into git.
7. Work style: write the main code fully first, run it, check the output,
   then review. Crypto changes must still pass `cargo test -p tree-core`.
8. Anything legal or app-store related: mark "변호사 확인 필요", do not guess.

## GitHub access
- Access comes from this session itself. Never ask the owner for keys or tokens.
- clone/pull/push: plain git (the session proxy authenticates). Work on `claude/<topic>` branches, never directly on `main`.
- PRs: `python3 .claude/skills/tree-deploy/scripts/pr.py` (uses `GH_TOKEN`, a placeholder the proxy replaces). Steps in `.claude/skills/tree-deploy/SKILL.md`.
- Repo not visible or push rejected: attach `moneyally/tree` with the `add_repo` tool (push access), retry once.
- Merging to `main` deploys nothing yet (no server). Deploy steps go into the skill once the server exists.

## Stack
Rust core + server + bot gateway; Android/desktop: Kotlin + Compose
Multiplatform; iOS: Swift + SwiftUI; bindings via UniFFI; web console:
TypeScript. Server host: Hetzner (owner already has a server).

## Current state (stage 0)
- `crates/tree-core`: MLS groups on OpenMLS 0.9, default ciphersuite
  `MLS_128_MLKEM768X25519_AES256GCM_SHA384_Ed25519` (IETF draft, provisional
  code point), X-Wing on libcrux also tested. Outer envelope seal (F-001).
  Feature registry with stage-1 features and permanent locks.
- `cargo run -p tree-core --example demo`, `cargo test -p tree-core`.

## Next
1. Persistent storage (SQLCipher) instead of in-memory OpenMLS storage.
2. Server: mailbox + one-time key package store (Rust, axum), Docker, Hetzner.
3. CLI client talking through the server.
4. Android shell + UniFFI bindings.

**Start here in a new session: `HANDOFF.md`** (GitHub access, current state, next work in order).
See also `docs/PROTOCOL.md`, `docs/THREAT_MODEL.md`, `docs/SECURITY_FINDINGS.md` and `docs/TESTING.md`.
