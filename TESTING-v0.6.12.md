# RelayLink 0.6.12 · Check your phone

## Before the switch

Keep the previous messaging app installed. Save any important attachments and back up important conversations using your usual method. Do not uninstall RelayLink or clear its storage. Private pictures, drafts and local settings could be lost.

Use an active carrier number and turn on mobile data. If your phone has multiple SIMs, choose a default SMS SIM in Android settings. Outgoing messages use that SIM. RCS and internet-only chat accounts are outside this build. Keep Google Messages available if you use RCS. If incoming messages stop after switching apps, consult [Google’s RCS instructions](https://support.google.com/messages/answer/7189714). Turning off RCS can remove you from RCS groups.

## Set up Messages

1. Open RelayLink → Messages. Tap **Set default SMS app**, then **Continue to Android**. Select RelayLink. If you see your inbox already, skip this step. Leave the default Phone setting alone.
2. Tap **Allow SMS permissions** and **Enable message notifications** if shown. Contact access lets RelayLink show names. If Android stops asking, use **Open app permissions** to review previously denied access.
3. In **Messages → ⋮ → Group messaging setup**, enter your own cellular number if the SIM does not supply it. Use the number for the default SMS SIM.
4. Check **Messages → ⋮ → Reception diagnostics** for the SMS role, SMS SIM and notification settings. The secondary SMS_RECEIVED probe runs only in debug builds. In the standard build look at SMS_DELIVER and SMS save for incoming texts.

## Verify before relying on it

Use a willing contact and harmless test content. Carrier messaging and mobile data charges may apply.

- Open a known contact from Recents and check their previous messages. Send one short text. Have the contact confirm it, then reply with RelayLink in the background. Tap the notification and verify that the reply appears once in the correct conversation.
- Send a picture with the + button and a short caption. Confirm it arrived. Have the contact send a different photo back while your screen is locked. Check the notification, photo and caption, then reopen the app and confirm the picture still opens.
- For groups, verify all recipients before replying to a small test group. Your own number should be excluded. Do not send if the participants are wrong. If recipients are uncertain, use **Retry recipient lookup**.
- Test a long text and a message with emoji. Check that received parts are combined. A successful send status is separate from confirmation that the recipient received it.
- Confirm the Phone setting and place a normal test call using the dialer.

## If something fails

- **No incoming text** — Check the default SMS app, SMS permissions, Spam and Archived. Ask for a carrier SMS. Check SMS_DELIVER and SMS save in Reception diagnostics. If delivery remains unreliable, switch back immediately.
- **Picture pending** — Check mobile data and the messaging SIM. Open **Messages → ⋮ → MMS recovery**. Wait for an active download to finish. **Retry download** contacts the carrier again. **Recheck saved MMS** reads the copy on this phone. Neither action replies. Expired messages may need to be sent again by the sender.
- **Picture too large** — Try one smaller photo. The outgoing limit is 280,000 bytes including the encoded message, or the carrier limit if lower. Incoming downloads are limited to 5 MiB. Some formats and carrier settings may be unsupported.
- **Outgoing error** — Review the message and any failure notice. Check with the recipient if delivery is uncertain before trying again. RelayLink does not automatically resend.
- **Switch back** — In Android Settings → Apps → Default apps (or Choose default apps) → SMS app, select the previous app. Leave the Phone app setting unchanged. Private RelayLink records are only available in RelayLink.

For troubleshooting, share only the status lines for the failed test from Reception diagnostics. Keep private conversations, phone numbers and verification codes out of screenshots.
