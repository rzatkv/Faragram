package com.faragram.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable fun SettingToggle(title: String, sub: String = "", key: String, default: Boolean,
                           icon: ImageVector? = null, iconColor: Color = Blue) {
    val ctx = LocalContext.current
    UiState.version
    var v by remember(key) { mutableStateOf(Prefs.bool(ctx, key, default)) }
    Row(Modifier.fillMaxWidth().pressScale { v = !v; Prefs.setBool(ctx, key, v) }
        .padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(iconColor),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (sub.isNotEmpty()) Text(sub, color = SecondaryText, fontSize = 13.sp)
        }
        Switch(v, { v = it; Prefs.setBool(ctx, key, it) },
            colors = SwitchDefaults.colors(checkedTrackColor = Blue))
    }
}

@Composable private fun NavRow(title: String, sub: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().pressScale(onClick).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(color),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp)
            if (sub.isNotEmpty()) Text(sub, color = SecondaryText, fontSize = 13.sp, maxLines = 1)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = SecondaryText)
    }
}

@Composable private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val dark = isDark()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(if (dark) Color(0xFF232E3B) else Color.White), content = content)
}

@Composable private fun SectionTitle(text: String) {
    Text(text, color = AccentText, fontWeight = FontWeight.Bold, fontSize = 14.sp,
        modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 4.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ChoiceRow(title: String, key: String, options: List<Pair<String, String>>) {
    val ctx = LocalContext.current
    UiState.version
    var v by remember(key) { mutableStateOf(Prefs.str(ctx, key, options.first().first)) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(title, fontSize = 16.sp)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, label) ->
                FilterChip(v == value, { v = value; Prefs.setStr(ctx, key, value) },
                    label = { Text(label) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = SelectedPill,
                        selectedLabelColor = AccentText))
            }
        }
    }
}

@Composable private fun SliderRow(title: String, key: String, range: IntRange, unit: String = "") {
    val ctx = LocalContext.current
    UiState.version
    var v by remember(key) { mutableIntStateOf(Prefs.int(ctx, key, range.first + (range.last - range.first) / 3)) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row { Text(title, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("$v$unit", color = AccentText, fontWeight = FontWeight.Bold) }
        Slider(v.toFloat(), { v = it.toInt(); Prefs.setInt(ctx, key, v) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(thumbColor = Blue, activeTrackColor = Blue))
    }
}

/** Telegram-style settings: profile header + grouped rows + sub-screens, all persisted. */
@Composable fun SettingsScreen(me: User, onLogout: () -> Unit) {
    var page by remember { mutableStateOf("main") }
    val dark = isDark()
    Box(Modifier.fillMaxSize().background(if (dark) DarkRecessed else Color(0xFFF2F4F5))) {
        AnimatedContent(page, transitionSpec = {
            if (targetState == "main")
                (slideInHorizontally { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
            else
                (slideInHorizontally { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 3 } + fadeOut())
        }, label = "settings") { p ->
            when (p) {
                "main" -> SettingsMain(me, onLogout) { page = it }
                "chat" -> SubPage("Chat Settings") { page = "main" } { ChatSettingsPage() }
                "appearance" -> SubPage("Appearance") { page = "main" } { AppearancePage() }
                "notif" -> SubPage("Notifications and Sounds") { page = "main" } { NotifPage() }
                "privacy" -> SubPage("Privacy and Security") { page = "main" } { PrivacyPage() }
                "data" -> SubPage("Data and Storage") { page = "main" } { DataPage() }
                "premium" -> SubPage("Faragram Premium") { page = "main" } { PremiumPage() }
                "devices" -> SubPage("Devices") { page = "main" } { DevicesPage(me) }
                "account" -> SubPage("Account") { page = "main" } { AccountPage(me) }
                "folders" -> SubPage("Chat Folders") { page = "main" } { FoldersPage() }
                "power" -> SubPage("Power Saving") { page = "main" } { PowerPage() }
                else -> SubPage("About") { page = "main" } { AboutPage() }
            }
        }
    }
}

@Composable private fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(54.dp),
            RoundedCornerShape(999.dp), tintAlpha = 0.55f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = AccentText) }
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        content()
    }
}

@Composable private fun SettingsMain(me: User, onLogout: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(me.name.ifEmpty { me.phone }, 64)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(me.name.ifEmpty { "No name" }, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            if (Prefs.bool(ctx, "premium_badge", true)) {
                                Spacer(Modifier.width(6.dp))
                                Icon(Icons.Default.Star, "Premium", tint = Color(0xFFC1165E),
                                    modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(me.phone, color = SecondaryText, fontSize = 14.sp)
                        if (!me.username.isNullOrEmpty())
                            Text("@" + me.username, color = AccentText, fontSize = 14.sp)
                    }
                    Icon(Icons.Default.QrCode2, "QR code", tint = AccentText)
                }
            }
            Card {
                NavRow("Account", "Number, Username, Bio", Icons.Default.Person,
                    Color(0xFF2A9EF1)) { go("account") }
                NavRow("Chat Settings", "Wallpaper, Night Mode, Animations", Icons.Default.ChatBubble,
                    Color(0xFF54CB68)) { go("chat") }
                NavRow("Privacy & Security", "Last Seen, Devices, Passkeys", Icons.Default.Lock,
                    Color(0xFF75787A)) { go("privacy") }
                NavRow("Notifications", "Sounds, Calls, Badges", Icons.Default.Notifications,
                    Color(0xFFFF516A)) { go("notif") }
                NavRow("Data and Storage", "Media download settings", Icons.Default.Storage,
                    Color(0xFF28C9B7)) { go("data") }
                NavRow("Chat Folders", "Sort chats into folders", Icons.Default.Folder,
                    Color(0xFF665FFF)) { go("folders") }
                NavRow("Devices", "Manage connected devices", Icons.Default.Devices,
                    Color(0xFFFFA85C)) { go("devices") }
                NavRow("Power Saving", "Reduce power usage on low charge", Icons.Default.BatterySaver,
                    Color(0xFF54CB68)) { go("power") }
                NavRow("Language", "English", Icons.Default.Language, Color(0xFF7B6CFF)) { go("about") }
            }
            Card {
                NavRow("Faragram Premium", "All features free on your server", Icons.Default.Star,
                    Color(0xFFC1165E)) { go("premium") }
                NavRow("Appearance", "Glass, themes, animations", Icons.Default.Palette,
                    Color(0xFF2A9EF1)) { go("appearance") }
                NavRow("Saved Messages", "Your cloud storage", Icons.Default.Bookmark,
                    Color(0xFF2A9EF1)) { go("about") }
                NavRow("Invite Friends", "", Icons.Default.PersonAdd, Color(0xFF54CB68)) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,
                            "Join me on Faragram, our private chat app. Ask me for an invite code!")
                    }
                    ctx.startActivity(Intent.createChooser(send, "Invite friends"))
                }
                NavRow("About Faragram", "Version 0.0.3", Icons.Default.Info, Color(0xFF75787A)) { go("about") }
            }
            Spacer(Modifier.height(14.dp))
            Card {
                Row(Modifier.fillMaxWidth().pressScale(onLogout).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Logout, null, tint = Color.Red)
                    Spacer(Modifier.width(13.dp))
                    Text("Log Out", color = Color.Red, fontSize = 16.sp)
                }
            }
        }
    }
}

@Composable private fun ChatSettingsPage() {
    val ctx = LocalContext.current
    UiState.version
    val radius = Prefs.int(ctx, "bubble_radius", 17)
    val textSize = Prefs.int(ctx, "text_size", 16)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) { BubblePreview(radius.dp, textSize) }
            SectionTitle("Chat background")
            Card {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("green", "blue", "violet", "sunset", "plain").forEach { name ->
                        val sel = Prefs.str(ctx, "wallpaper", "green") == name
                        Box(Modifier.size(52.dp).clip(CircleShape)
                            .background(Brush.verticalGradient(wallpaperColors(name, isDark())))
                            .border(if (sel) 3.dp else 1.dp,
                                if (sel) Blue else Color.White.copy(alpha = 0.6f), CircleShape)
                            .clickable { Prefs.setStr(ctx, "wallpaper", name) },
                            contentAlignment = Alignment.Center) {
                            if (sel) Icon(Icons.Default.Check, null, tint = Color.White)
                        }
                    }
                }
                ChoiceRow("Pattern", "wallpaper_pattern",
                    listOf("dots" to "Dots", "waves" to "Waves", "none" to "None"))
            }
            SectionTitle("Messages")
            Card {
                SliderRow("Message text size", "text_size", 13..22)
                SliderRow("Bubble corner radius", "bubble_radius", 8..24)
                SettingToggle("Enter to send", "Hardware keyboard", "enter_send", false)
                SettingToggle("Raise to speak", "", "raise_speak", false)
                SettingToggle("Send by shake", "Undo send", "shake_undo", true)
                SettingToggle("Save to gallery", "Photos and videos", "save_gallery", false)
                SettingToggle("In-app browser", "", "in_app_browser", true)
                SettingToggle("Share sheet", "Direct share targets", "share_sheet", true)
            }
            SectionTitle("Stickers and emoji")
            Card {
                SettingToggle("Animated emoji", "", "animated_emoji", true)
                SettingToggle("Large emoji", "Single emoji messages", "large_emoji", true)
                SettingToggle("Suggest stickers", "", "suggest_stickers", true)
                SettingToggle("Loop animated stickers", "", "loop_stickers", true)
            }
            SectionTitle("Christmas snow")
            Card {
                ChoiceRow("Snow in chats", "snow_mode",
                    listOf("seasonal" to "Seasonal", "on" to "On", "off" to "Off"))
            }
        }
    }
}

@Composable private fun AppearancePage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            SectionTitle("Night mode")
            Card {
                ChoiceRow("Theme", "theme",
                    listOf("system" to "System", "light" to "Light", "dark" to "Dark"))
                SettingToggle("Auto-night mode", "Sunset to sunrise", "auto_night", false)
                SettingToggle("True black (AMOLED)", "Pure black backgrounds", "amoled", false)
            }
            SectionTitle("Glass and motion")
            Card {
                SettingToggle("Glass blur", "Real backdrop blur on bars", "glass_blur", true,
                    Icons.Default.BlurOn, Color(0xFF7B6CFF))
                SettingToggle("Animations", "Turn off on weak phones", "animations", true,
                    Icons.Default.Animation, Color(0xFF2A9EF1))
                SettingToggle("Animated profile photos", "", "animated_avatars", true)
            }
            SectionTitle("Chat list")
            Card {
                SettingToggle("Chat folders", "All / Personal / Groups", "premium_folders", true)
                SettingToggle("Show archived chats", "", "show_archived", true)
                SettingToggle("Swipe for archive", "", "swipe_archive", true)
            }
        }
    }
}

@Composable private fun NotifPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                SettingToggle("Message notifications", "", "notif_messages", true,
                    Icons.Default.Notifications, Color(0xFFFF516A))
                SettingToggle("Group notifications", "", "notif_groups", true)
                SettingToggle("In-app sounds", "", "notif_sounds", true)
                SettingToggle("In-app vibrate", "", "notif_vibrate", true)
                SettingToggle("In-app preview", "Show message text", "notif_preview", true)
                SettingToggle("Badge counter", "Unread on app icon", "notif_badge", true)
                SettingToggle("Contact joined Faragram", "", "notif_joined", true)
            }
        }
    }
}

@Composable private fun PrivacyPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                SettingToggle("Show online status", "Last seen & online", "privacy_online", true,
                    Icons.Default.Visibility, Color(0xFF54CB68))
                SettingToggle("Read receipts", "", "privacy_read", true)
                SettingToggle("Profile photo", "Everyone", "privacy_photo", true)
                SettingToggle("Forwarded messages", "Link to my account", "privacy_forward", true)
                SettingToggle("Calls", "My contacts only", "privacy_calls", true)
            }
            SectionTitle("Security")
            Card {
                SettingToggle("Passcode lock", "Lock app with PIN", "passcode_lock", false,
                    Icons.Default.Pin, Color(0xFF2A9EF1))
                SettingToggle("Fingerprint unlock", "", "fingerprint", false)
                SettingToggle("Two-step verification", "Extra password", "two_step", false)
                SettingToggle("Secret chat self-destruct", "Timer by default", "secret_timer", false)
                SettingToggle("Delete my account if away", "6 months", "auto_delete", false)
            }
        }
    }
}

@Composable private fun DataPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            SectionTitle("Auto-download media")
            Card {
                Text("On mobile data", fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp))
                SettingToggle("Photos", "", "dl_mobile_photos", true)
                SettingToggle("Videos", "Up to 10 MB", "dl_mobile_videos", false)
                SettingToggle("Files", "Up to 10 MB", "dl_mobile_files", false)
                Text("On Wi-Fi", fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                SettingToggle("Photos", "", "dl_wifi_photos", true)
                SettingToggle("Videos", "Up to 100 MB", "dl_wifi_videos", true)
                SettingToggle("Files", "Up to 100 MB", "dl_wifi_files", true)
                Text("While roaming", fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                SettingToggle("Photos", "", "dl_roam_photos", false)
                SettingToggle("Videos", "", "dl_roam_videos", false)
                SettingToggle("Files", "", "dl_roam_files", false)
            }
            SectionTitle("Storage")
            Card {
                SettingToggle("Keep media", "Forever", "keep_media", true)
                SettingToggle("Stream videos", "Play while downloading", "stream_video", true)
                SettingToggle("Save to gallery", "", "save_gallery", false)
            }
            SectionTitle("Proxy and calls")
            Card {
                SettingToggle("Use proxy", "Own server, usually off", "use_proxy", false)
                SettingToggle("Less data for calls", "", "calls_less_data", false)
            }
        }
    }
}

@Composable private fun PremiumPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Star, null, tint = Color(0xFFC1165E), modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Premium is admin-controlled", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("On your own Faragram server the admin decides which features are free " +
                        "or premium, per user. File limit is 2 GB, adjustable up to 4 GB in the web panel.",
                        color = SecondaryText, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                }
            }
            Card {
                SettingToggle("Premium badge", "", "premium_badge", true)
                SettingToggle("Animated avatar", "", "premium_anim_avatar", true)
                SettingToggle("Emoji reactions", "", "premium_emoji", true)
                SettingToggle("Premium themes", "", "premium_themes", true)
                SettingToggle("Larger uploads", "Up to server limit", "premium_upload", true)
                SettingToggle("Faster downloads", "", "premium_speed", true)
                SettingToggle("Voice-to-text", "", "premium_voice_text", true)
                SettingToggle("No ads", "Always", "premium_no_ads", true)
            }
        }
    }
}

@Composable private fun DevicesPage(me: User) {
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PhoneAndroid, null, tint = AccentText, modifier = Modifier.size(34.dp))
            Spacer(Modifier.width(13.dp))
            Column {
                Text("This phone", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(me.phone + " · active now", color = SecondaryText, fontSize = 13.sp)
            }
        }
    }
}

@Composable private fun AboutPage() {
    Card {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState())) {
            Text("Faragram", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Version 0.0.3", color = SecondaryText)
            Spacer(Modifier.height(8.dp))
            Text("Private invite-only chat on your own Iranian VPS. Direct and secret chats " +
                "are end-to-end encrypted. No stories, no channels, just chat.",
                color = SecondaryText, fontSize = 14.sp)
        }
    }
}


@Composable private fun AccountPage(me: User) {
    Card {
        NavRow("Phone Number", me.phone, Icons.Default.Phone, Color(0xFF2A9EF1)) {}
        NavRow("Username", if (me.username.isNullOrEmpty()) "Not set" else "@" + me.username,
            Icons.Default.AlternateEmail, Color(0xFF54CB68)) {}
        NavRow("Bio", "Add a few words about yourself", Icons.Default.Info, Color(0xFF75787A)) {}
        NavRow("Birthday", "Not set", Icons.Default.Cake, Color(0xFFFF516A)) {}
    }
}

@Composable private fun FoldersPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                SettingToggle("All Chats", "", "folder_all", true, Icons.Default.Chat, Color(0xFF2A9EF1))
                SettingToggle("Personal", "", "folder_personal", true)
                SettingToggle("Groups", "", "folder_groups", true)
                SettingToggle("Unread", "", "folder_unread", false)
                SettingToggle("Show folder tabs", "Above chat list", "premium_folders", true)
            }
        }
    }
}

@Composable private fun PowerPage() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item {
            Card {
                SettingToggle("Power saving", "On low charge", "power_saving", false,
                    Icons.Default.BatterySaver, Color(0xFF54CB68))
                SettingToggle("Glass blur effects", "Off saves battery", "glass_blur", true)
                SettingToggle("Animations", "", "animations", true)
                SettingToggle("Autoplay videos", "", "autoplay_video", true)
                SettingToggle("Animated stickers", "", "loop_stickers", true)
            }
        }
    }
}

/** Profile tab, Telegram 12.4 four-tab layout: Chats, Contacts, Settings, Profile. */
@Composable fun ProfileScreen(me: User, onLogout: () -> Unit) {
    val dark = isDark()
    LazyColumn(Modifier.fillMaxSize().background(if (dark) DarkRecessed else Color(0xFFF2F4F5)),
        contentPadding = PaddingValues(top = 84.dp, bottom = 96.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(me.name.ifEmpty { me.phone }, 96)
                Spacer(Modifier.height(12.dp))
                Text(me.name.ifEmpty { "No name" }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(if (Demo.enabled) "Demo mode, offline" else "online", color = AccentText, fontSize = 14.sp)
            }
            Card {
                NavRow("Phone Number", me.phone, Icons.Default.Phone, Color(0xFF2A9EF1)) {}
                NavRow("Username", if (me.username.isNullOrEmpty()) "Not set" else "@" + me.username,
                    Icons.Default.AlternateEmail, Color(0xFF54CB68)) {}
                NavRow("Bio", "Add a few words about yourself", Icons.Default.Info, Color(0xFF75787A)) {}
                NavRow("Saved Messages", "Your cloud storage", Icons.Default.Bookmark, Color(0xFF2A9EF1)) {}
                NavRow("My Groups", "", Icons.Default.Groups, Color(0xFF665FFF)) {}
            }
            Spacer(Modifier.height(14.dp))
            Card {
                Row(Modifier.fillMaxWidth().pressScale(onLogout).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Logout, null, tint = Color.Red)
                    Spacer(Modifier.width(13.dp))
                    Text("Log Out", color = Color.Red, fontSize = 16.sp)
                }
            }
        }
    }
}
