from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
base = root/'app/src/main/java/com/pgdevhouse/callerlens'
def read(name): return (base/name).read_text()
main=read('MainActivity.kt'); call=read('CallActivity.kt'); ui=read('RelayLinkSettings.kt')
theme=read('ui/theme/RelayLinkTheme.kt'); model=read('data/PersonalizationModel.kt'); store=read('data/PersonalizationStore.kt')
repo=read('messaging/SmsRepository.kt'); notifications=read('messaging/NotificationPreferences.kt')
message=read('messaging/MessageModel.kt'); messages=read('MessagesScreen.kt'); details=read('ConversationOrganizationUI.kt')
assets=root/'app/src/main/assets/about'
checks={
 'Version 0.6.13 build 34': all(x in (root/'app/build.gradle.kts').read_text() for x in ('versionCode = 34','versionName = "0.6.13"')),
 'Settings replaced with actual categories': 'RelayLinkSettings(' in main and all(f'"{x}"' in ui for x in ('Appearance','Calling','Messaging','Notifications','Privacy','About RelayLink')) and 'ProtectionEntryCard(onClick = onProtection)' in ui,
 'Settings retains setup and calling preferences': all(x in ui for x in ('onDefaultPhone','onPermissions','onFullScreen','onKeepScreenOn','onKeypadSearch','onVoicemail','DeepLookupSettings()')) and 'onDefaultPhone = {' in main,
 'Settings subpages support Android Back': 'BackHandler(enabled = page != SettingsSection.HOME)' in ui and 'SettingsSection.POLICY -> runCatching { SettingsSection.valueOf(policyParent)' in ui,
 'Legacy theme choice preserved': 'prefs.getBoolean("dark_mode", true)' in store and 'enumPreference(prefs.getString("theme_mode", null), legacy)' in store,
 'All appearance choices persisted': all(f'putString("{key}"' in store for key in ('theme_mode','accent_style','bubble_style','message_text_size','conversation_density')),
 'Main and call screen observe theme changes and system mode': all('PersonalizationStore.revision.collectAsState()' in x and 'appearance.dark(isSystemInDarkTheme())' in x for x in (main,call)),
 'System bar contrast follows theme': all('isAppearanceLightStatusBars = !dark' in x and 'isAppearanceLightNavigationBars = !dark' in x for x in (main,call)),
 'Default Blue Slate palette remains intact': 'AccentStyle.BLUE -> null' in theme and 'val accent: AccentStyle = AccentStyle.BLUE' in model,
 'Five accents and five bubble palettes available': all('AccentStyle.'+x in theme for x in ('BLUE','TEAL','VIOLET','AMBER','ROSE')) and all('BubbleStyle.'+x in theme for x in ('ACCENT','NEUTRAL','MINT','LAVENDER','SKY')),
 'Preview uses real theme and bubble styles': 'outgoingBubbleColors()' in ui and 'messageBodyStyle()' in ui and 'Live conversation preview' in ui,
 'Real outgoing bubbles use paired contrasting colors': 'else bubbleColors.first' in messages and 'else bubbleColors.second' in messages,
 'Search highlighting remains visually distinct': 'if (highlighted) MaterialTheme.colorScheme.tertiaryContainer' in messages and 'MaterialTheme.colorScheme.onTertiaryContainer' in messages,
 'Message text size applied to actual SMS/MMS and composer': 'Text(highlightedMessage(body, query, onWebLink = if (linksEnabled) openLink else null), style = messageBodyStyle())' in messages and 'part.mime == "text/plain" -> SelectableMessageText' in messages and 'textStyle = messageBodyStyle()' in messages,
 'Layout density affects actual lists and padding': 'appearance.density == ConversationDensity.COMPACT' in messages and 'if (compact) 2.dp else 6.dp' in messages and 'if (compact) 5.dp else 10.dp' in messages,
 'Restore appearance defaults only': 'onAppearance(AppearanceSettings())' in ui and 'setAppearance(value: AppearanceSettings)' in store and '.clear()' not in store,
 'Default preview remains on, review alerts opt-in': 'val previews: Boolean = true, val warnings: Boolean = true, val reviewAlerts: Boolean = false' in model,
 'Global notification choices persist across restart': all(f'putBoolean("{key}"' in store for key in ('message_previews','spam_warning_notifications','spam_review_notifications')),
 'Previous Android text channel ID and user settings preserved': 'internal const val SMS_CHANNEL = "caller_lens_sms"' in repo and 'manager.getNotificationChannel(SMS_CHANNEL) == null' in notifications and 'deleteNotificationChannel' not in notifications,
 'Warning channel initially inherits normal settings': 'setSound(existing.sound, existing.audioAttributes)' in notifications and 'enableVibration(existing.shouldVibrate())' in notifications,
 'Spam review has independent initially quiet channel': 'SPAM_REVIEW_CHANNEL, "Spam inbox alerts", NotificationManager.IMPORTANCE_LOW' in notifications and 'setSound(null, null)' in notifications,
 'Sound and vibration open Android category settings': 'Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS' in notifications and 'Settings.EXTRA_CHANNEL_ID' in notifications and all(f'openChannel({c})' in ui for c in ('SMS_CHANNEL','SPAM_WARNING_CHANNEL','SPAM_REVIEW_CHANNEL')),
 'Single global mute gate applies before spam alerts': repo.index('conversation.muted) return') < repo.index('!notificationSettings.reviewAlerts) return') and repo.index('ProtectionStore(context).received') < repo.index('conversation.muted) return'),
 'Warning and review notifications optional independent channels': 'ProtectionAction.REVIEW -> SPAM_REVIEW_CHANNEL' in repo and 'ProtectionAction.WARN -> SPAM_WARNING_CHANNEL' in repo and '!notificationSettings.warnings) return' in repo,
 'Review alert generic and routes to Spam': 'ProtectionAction.REVIEW -> "Spam inbox"' in repo and 'ProtectionAction.REVIEW -> "A conversation is ready to review"' in repo and 'putExtra(OPEN_SPAM, true)' in repo and 'showSpam = !sendTo && intent.getBooleanExtra(OPEN_SPAM, false)' in main,
 'Review alert no direct reply or mark read actions': 'preview != null && protection != ProtectionAction.REVIEW)' in repo,
 'Hidden preview applies globally and individually': 'deliveryIssue || (global.previews && !hideForThread)' in model and 'notificationShowsPreview(notificationSettings, conversation.hidePreview, saveFailed)' in repo and '!showPreview -> "New message"' in repo and '!showPreview -> if (protection == ProtectionAction.WARN) "Possible spam" else "RelayLink"' in repo,
 'Hidden notifications do not offer quick reply': 'if (showPreview && mmsRecipients(replyAddress.orEmpty()) != null)' in repo,
 'Existing notification privacy and failure notices preserved': 'setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(publicVersion)' in repo and 'saveFailed -> "Switch to your normal messaging app and ask the sender to resend."' in repo,
 'Preview stored in new independent flag bit': '(if (hidePreview) 16 else 0)' in message and '(flags and 16) != 0' in message and 'val hidePreview: Boolean = false' in message,
 'Per-conversation preview control accessible in details and menu': 'preferences.hidePreview' in details and 'it.copy(hidePreview = checked)' in details and 'it.copy(hidePreview = !it.hidePreview)' in messages,
 'Tightening global privacy cancels only message channels': 'manager.activeNotifications.filter' in notifications and 'channel in listOf(SMS_CHANNEL, SPAM_WARNING_CHANNEL)' in notifications and 'manager.cancel(it.tag, it.id)' in notifications and 'cancelAll()' not in notifications,
 'Privacy writes and posting coordinate without exposing stale snapshot': 'synchronized(MessageNotificationGate.lock)' in notifications and 'synchronized(MessageNotificationGate.lock)' in repo and 'synchronized(MessageNotificationGate.lock)' in messages and 'PersonalizationStore(context).notifications() != notificationSettings' in repo,
 'Actual installed app name/version and build rather than hardcoded screen version': 'getPackageInfo(context.packageName, 0)' in ui and 'info.longVersionCode' in ui and 'Version ${identity.version} · build ${identity.build}' in ui,
 'User supplied website in app asset with explicit launch': (assets/'website_url.txt').read_text().strip() == 'https://pgdevhouse.vercel.app/' and 'openWebsite(context, website)' in ui and 'Intent.ACTION_VIEW' in ui,
 'About includes release notes, privacy, licenses, and diagnostics': all(x in ui for x in ('"release_notes.txt"','"privacy.txt"','"third_party.txt"','"apache-2.0.txt"','"Copy diagnostic information"','"Report a bug"')),
 'About bundled content and direct-dependency license': all((assets/n).stat().st_size>50 for n in ('release_notes.txt','privacy.txt','third_party.txt','apache-2.0.txt')) and 'Apache License' in (assets/'apache-2.0.txt').read_text(),
 'Bug report explicit email draft and copy fallback, no send': 'pgdevhouse@gmail.com' in ui and 'Intent.ACTION_SENDTO' in ui and 'Intent.EXTRA_TEXT, reportBody()' in ui and 'Copy report' in ui and 'No email app found' in ui,
 'Diagnostic metadata only and optional report inclusion': 'ReceptionDiagnostics.snapshot(context)' in ui and 'if (includeDiagnostics)' in ui and 'Review your report before sending' in ui and 'ClipboardManager::class.java' in ui,
 'Conversation navigation hotfix remains': 'fun openConversation(item: SmsConversation, message: SmsRow? = null, search: String = "")' in messages,
}
for label, ok in checks.items():
 assert ok,label
 print('PASS:',label)
# Check foreground/background contrast for all newly authored custom color pairs.
def luminance(rgb):
 vals=[int(rgb[i:i+2],16)/255 for i in (0,2,4)]
 return sum(k*(v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4) for k,v in zip((.2126,.7152,.0722),vals))
def contrast(a,b):
 a,b=sorted((luminance(a),luminance(b))); return (b+.05)/(a+.05)
count=0
for line in theme.splitlines():
 if '-> AccentPalette(' in line:
  colors=re.findall(r'0xFF([0-9A-F]{6})',line)
  assert len(colors)==7,line
  pairs=[(colors[0],colors[1]),(colors[2],colors[3]),(colors[4],'FFFFFF'),(colors[5],colors[6])]
 elif 'BubbleStyle.' in line and 'if (dark) Color' in line:
  colors=re.findall(r'0xFF([0-9A-F]{6})',line)
  assert len(colors)==4
  pairs=[(colors[0],colors[1]),(colors[2],colors[3])]
 else: continue
 for a,b in pairs:
  assert contrast(a,b)>=4.5,(a,b,contrast(a,b))
  count+=1
  print('PASS: color pair contrast',a,b,round(contrast(a,b),2))
print(f'{len(checks)+count} personalization source and palette checks passed')
