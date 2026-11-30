package app.tree.shared.webapp

/**
 * Texts of the mini app sheet. English as the reference's
 * `res/values/strings.xml` (line numbers below), the reference's name
 * replaced by Secretgram; Korean ours.
 */
internal object WebAppStrings {
    val en = mapOf(
        "wa_open_bot" to "Open bot", // strings.xml:3755 BotWebViewOpenBot
        "wa_settings" to "Settings", // :3754 BotWebViewSettings
        "wa_reload" to "Reload page", // :3758 BotWebViewReloadPage
        "wa_add_home" to "Add to Home screen", // :1493 AddShortcut
        "wa_share" to "Share", // :3735 BotShare
        "wa_terms" to "Terms of Use", // :3756 BotWebViewToS
        "wa_privacy" to "Privacy Policy", // :8758 BotPrivacyPolicy
        "wa_report" to "Report", // :3760 BotWebViewReportBot
        "wa_delete_bot" to "Delete bot", // :3759 BotWebViewDeleteBot
        "wa_changes_lost" to "Changes that you made may not be saved.", // :3763
        "wa_close_anyway" to "Close anyway", // :3764
        "wa_write_title" to "Allow messaging", // :3765
        "wa_write_message" to "Allow this bot to send you messages?", // :3766
        "wa_allow" to "Allow", // :3761 BotWebViewRequestAllow
        "wa_dont_allow" to "Don't Allow", // :3762
        "wa_ok" to "OK", // :3800
        "wa_close" to "Close", // :3775
        "wa_cancel" to "Cancel", // :3773
        "wa_phone_title" to "Share your phone number?", // :4033 ShareYouPhoneNumberTitle
        // :4035 AreYouSureShareMyContactInfoWebapp. Secretgram has no phone
        // numbers: the bot gets your contact card (account) instead.
        "wa_phone_message" to "**%s** will know your contact card. This can be useful for integration with other services.",
        "wa_share_contact" to "Share contact", // :2007
        "wa_biometry_title" to "Allow biometry", // :8103
        "wa_biometry_message" to "Do you want to allow **%s** to use biometry?", // :8104
        "wa_emoji_access" to "**%1\$s** requests access to set your **emoji status**. You will be able to revoke this access in the profile page of **%2\$s**.", // :9287
        "wa_emoji_access_granted" to "**%s** can now set your emoji status anytime.", // :9301
        "wa_emoji_set" to "Do you want to set this emoji status suggested by **%1\$s**?", // :9279
        "wa_emoji_confirm" to "Confirm", // :9278
        "wa_emoji_updated" to "Your emoji status is updated.", // :9302
        "wa_decline" to "Decline", // :9290
        "wa_location_access" to "**%1\$s** requests access to your location. You will be able to revoke this access in the profile page of **%2\$s**.", // :9288
        "wa_location_granted" to "**%s** can now have access to your location", // :9298
        "wa_download_title" to "Download Document", // :9306
        "wa_download_text" to "**%s** suggests you download the following file:", // :9307
        "wa_download" to "Download", // :9308
        "wa_downloading" to "Downloading...", // :9320
        "wa_downloaded" to "File saved to Downloads", // :9321
        "wa_share_message" to "Share Message", // :9309
        "wa_share_preview" to "Message preview", // :9310
        "wa_share_info" to "%s mini app suggests you to send this message to a chat you select.", // :9311
        "wa_share_with" to "Share with...", // :9312
        "wa_shared_to" to "Sent message to **%s**", // :9314
        "wa_disclaimer_subtitle" to "You are about to use a mini app operated by an independent party **not affiliated with Secretgram**. You must agree to the Terms of Use of mini apps to continue.", // :7391
        "wa_disclaimer_check" to "I agree to the **Terms of Use**", // :7392
        "wa_start_permission" to "By launching this mini app, you agree to the **Terms of Service for Mini Apps**.", // :6534
        "wa_open" to "Open", // :3771
        "wa_open_app" to "Open App", // :6539 BotWebAppInstantViewOpen
        "wa_not_available" to "WebView not available. Please update it to use WebView bots.", // :5638
        "wa_website_says" to "%s says", // :9911
        "wa_open_link_title" to "Open Link", // :1337
        "wa_open_link" to "Do you want to open %1\$s?", // :1338
        "wa_remove_title" to "Remove bot", // :3752
        "wa_remove" to "This will remove **%1\$s** shortcuts from all menus.", // :5611
        "wa_restore_title" to "Import Data", // :9817
        "wa_unknown_error" to "Unknown error", // :1173
        "wa_scan_qr" to "Scan QR code",
        "wa_choose_chat" to "Choose a chat",
        "wa_home_added" to "Shortcut added",
        "wa_story_unsupported" to "This file can't be posted as a story.",
    )

    val ko = mapOf(
        "wa_open_bot" to "봇 열기",
        "wa_settings" to "설정",
        "wa_reload" to "페이지 새로고침",
        "wa_add_home" to "홈 화면에 추가",
        "wa_share" to "공유",
        "wa_terms" to "이용 약관",
        "wa_privacy" to "개인정보 처리방침",
        "wa_report" to "신고",
        "wa_delete_bot" to "봇 삭제",
        "wa_changes_lost" to "변경한 내용이 저장되지 않을 수 있어요.",
        "wa_close_anyway" to "그래도 닫기",
        "wa_write_title" to "메시지 허용",
        "wa_write_message" to "이 봇이 메시지를 보내도록 허용할까요?",
        "wa_allow" to "허용",
        "wa_dont_allow" to "허용 안 함",
        "wa_ok" to "확인",
        "wa_close" to "닫기",
        "wa_cancel" to "취소",
        "wa_phone_title" to "연락처를 공유할까요?",
        "wa_phone_message" to "**%s**이(가) 회원님의 연락처 카드를 알게 돼요. 다른 서비스와 연동할 때 쓸 수 있어요.",
        "wa_share_contact" to "연락처 공유",
        "wa_biometry_title" to "생체 인증 허용",
        "wa_biometry_message" to "**%s**이(가) 생체 인증을 쓰도록 허용할까요?",
        "wa_emoji_access" to "**%1\$s**이(가) **이모지 상태**를 설정할 권한을 요청해요. 이 권한은 **%2\$s**의 프로필에서 언제든 취소할 수 있어요.",
        "wa_emoji_access_granted" to "이제 **%s**이(가) 언제든 이모지 상태를 설정할 수 있어요.",
        "wa_emoji_set" to "**%1\$s**이(가) 추천한 이 이모지 상태로 설정할까요?",
        "wa_emoji_confirm" to "확인",
        "wa_emoji_updated" to "이모지 상태를 바꿨어요.",
        "wa_decline" to "거절",
        "wa_location_access" to "**%1\$s**이(가) 위치 접근 권한을 요청해요. 이 권한은 **%2\$s**의 프로필에서 언제든 취소할 수 있어요.",
        "wa_location_granted" to "이제 **%s**이(가) 위치에 접근할 수 있어요",
        "wa_download_title" to "문서 다운로드",
        "wa_download_text" to "**%s**이(가) 이 파일을 내려받으라고 제안해요:",
        "wa_download" to "다운로드",
        "wa_downloading" to "내려받는 중...",
        "wa_downloaded" to "다운로드 폴더에 저장했어요",
        "wa_share_message" to "메시지 공유",
        "wa_share_preview" to "메시지 미리보기",
        "wa_share_info" to "%s 미니앱이 고른 대화에 이 메시지를 보내자고 제안해요.",
        "wa_share_with" to "공유할 대화...",
        "wa_shared_to" to "**%s**에게 메시지를 보냈어요",
        "wa_disclaimer_subtitle" to "**Secretgram과 관계없는** 독립된 운영자의 미니앱을 쓰려고 해요. 계속하려면 미니앱 이용 약관에 동의해야 해요.",
        "wa_disclaimer_check" to "**이용 약관**에 동의해요",
        "wa_start_permission" to "이 미니앱을 실행하면 **미니앱 서비스 약관**에 동의하는 거예요.",
        "wa_open" to "열기",
        "wa_open_app" to "앱 열기",
        "wa_not_available" to "WebView를 쓸 수 없어요. WebView 봇을 쓰려면 업데이트하세요.",
        "wa_website_says" to "%s의 메시지",
        "wa_open_link_title" to "링크 열기",
        "wa_open_link" to "%1\$s을(를) 열까요?",
        "wa_remove_title" to "봇 삭제",
        "wa_remove" to "**%1\$s**의 바로가기를 모든 메뉴에서 지워요.",
        "wa_restore_title" to "데이터 가져오기",
        "wa_unknown_error" to "알 수 없는 오류",
        "wa_scan_qr" to "QR 코드 스캔",
        "wa_choose_chat" to "대화 고르기",
        "wa_home_added" to "바로가기를 추가했어요",
        "wa_story_unsupported" to "이 파일은 스토리로 올릴 수 없어요.",
    )
}
