package com.faragram.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.navigation.compose.NavHost
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.faragram.app.R
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

// Telegram-pattern metrics (measured public references, no copied assets): accent #229AF0,
// outgoing #EFFFDE, incoming white, wallpaper green #90BB8A, ticks #5DB050, bubble radius 17dp,
// floating bottom nav 55dp, search 40dp #F4F4F5, conversation capsules 45dp translucent.
val Blue = Color(0xFF229AF0)
val AccentText = Color(0xFF168BDB)
val BubbleMe = Color(0xFFEFFFDE)
val BubbleMeDark = Color(0xFF2B5278)
val BubbleInDark = Color(0xFF232E3B)
val ChatBg = Color(0xFF90BB8A)
val TickBlue = Color(0xFF5DB050)
val UnreadGreen = Color(0xFF0ACF83)
val SecondaryText = Color(0xFF75787A)
val SearchFill = Color(0xFFF4F4F5)
val SelectedPill = Color(0xFFE9F3F9)
val FolderPill = Color(0xFFE6F1F9)
val DarkPage = Color(0xFF1D2733)
val DarkRecessed = Color(0xFF151E27)
val GlassLight = Color.White.copy(alpha = 0.86f)
val GlassDark = Color(0xFF232E3B).copy(alpha = 0.88f)

data class User(val id: Int, val phone: String, val name: String, val username: String?)
data class ChatItem(val id: Int, val kind: String, val title: String, val last: String, val unread: Int,
                    val lastTime: String = "", val peerId: Int = 0, val peerKey: String? = null,
                    val peerOnline: Boolean = false, val muted: Boolean = false, val pinnedChat: Boolean = false)
data class Msg(val id: Int, val senderId: Int, val senderName: String, val body: String, val time: String, val encrypted: Boolean = false,
    val reactions: String = "", val pinned: Boolean = false, val edited: Boolean = false,
    val forwardedFrom: String = "", val kind: String = "text", val pollOptions: List<String> = emptyList(),
    val pollVotes: Map<Int,Int> = emptyMap(), val replyTo: Int? = null)
data class ContactItem(val id: Int, val phone: String, val name: String, val user: User?)

object Api {
    private val client = OkHttpClient()
    var base = BuildConfig.SERVER_URL // own VPS, set at build time, not user-facing
    var token = ""
    suspend fun call(method: String, path: String, body: JSONObject? = null): String {
        if (Demo.enabled) return Demo.call(method, path, body)
        return withContext(Dispatchers.IO) {
        val b = Request.Builder().url(base.trimEnd('/') + path)
        if (token.isNotEmpty()) b.header("Authorization", "Bearer $token")
        when (method) {
            "GET" -> b.get()
            "DELETE" -> b.delete()
            "PUT" -> b.put((body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType()))
            "PATCH" -> b.patch((body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType()))
            else -> b.post((body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType()))
        }
        client.newCall(b.build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw Exception(try { JSONObject(text).optString("detail", text) } catch (e: Exception) { text })
            text
        }
        }
    }
    fun ws(onMessage: (JSONObject) -> Unit): WebSocket {
        val url = base.replace("http://", "ws://").replace("https://", "wss://").trimEnd('/') + "/ws?token=$token"
        return client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                try { onMessage(JSONObject(text)) } catch (_: Exception) {}
            }
        })
    }
}

fun parseUser(o: JSONObject) = User(o.optInt("id"), o.optString("phone"), o.optString("name"),
    if (o.isNull("username")) null else o.optString("username"))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val prefs = getSharedPreferences("faragram", Context.MODE_PRIVATE)
            UiState.version
            val dark = when (prefs.getString("theme", "system")) {
                "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            val haze = remember { dev.chrisbanes.haze.HazeState() }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr,
                LocalIsDark provides dark, LocalHaze provides haze) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Blue, background = DarkPage, surface = DarkPage, onBackground = Color(0xFFE9EEF4), onSurface = Color(0xFFE9EEF4)) else lightColorScheme(primary = Blue, background = Color.White, surface = Color.White)) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() } }
            }
        }
    }
}

@Composable
fun Avatar(name: String, size: Int = 52, online: Boolean = false) {
    val gradients = listOf(
        listOf(Color(0xFFFF885E), Color(0xFFFF516A)), listOf(Color(0xFFFFCD6A), Color(0xFFFFA85C)),
        listOf(Color(0xFF82B1FF), Color(0xFF665FFF)), listOf(Color(0xFFA0DE7E), Color(0xFF54CB68)),
        listOf(Color(0xFF53EDD6), Color(0xFF28C9B7)), listOf(Color(0xFF72D5FD), Color(0xFF2A9EF1)),
        listOf(Color(0xFFE0A2F3), Color(0xFFD669ED)))
    Box(Modifier.size(size.dp).clip(CircleShape)
        .background(Brush.verticalGradient(gradients[name.hashCode().mod(gradients.size)])),
        contentAlignment = Alignment.Center) {
        Text(name.trim().firstOrNull()?.toString() ?: "?", color = Color.White,
            fontSize = (size / 2.4).sp, fontWeight = FontWeight.Bold)
        if (online) Box(Modifier.align(Alignment.BottomEnd).size((size / 4).dp)
            .clip(CircleShape).background(Color.White).padding(2.dp)) {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(UnreadGreen))
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("faragram", Context.MODE_PRIVATE) }
    var me by remember { mutableStateOf<User?>(null) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        Api.base = BuildConfig.SERVER_URL
        Api.token = prefs.getString("token", "")!!
        if (Api.token.isNotEmpty()) try {
            me = parseUser(JSONObject(Api.call("GET", "/me")))
        } catch (_: Exception) { Api.token = "" }
    }
    LaunchedEffect(me?.id) {
        if (me != null) try {
            Api.call("PUT", "/me/public-key",
                JSONObject().put("public_key", E2ee.publicKey(ctx)).put("key_alg", E2ee.ALG))
        } catch (_: Exception) { }
    }
    fun enterDemo() {
        Demo.enabled = true
        Prefs.setStr(ctx, "snow_mode", "on")
        me = User(1, "Demo mode - offline", "Reza (Demo)", "reza_demo")
    }
    AnimatedScreen(me == null) { isLogin ->
        if (isLogin) LoginScreen(prefs, onError = { error = it }, onDemo = { enterDemo() }) { user -> me = user }
        else HomeScreen(me!!, onLogout = {
            Demo.enabled = false
            Api.token = ""; prefs.edit().remove("token").apply(); me = null
        })
    }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" },
        confirmButton = { TextButton(onClick = { error = ""; enterDemo() }) { Text("Try Demo") } },
        dismissButton = { TextButton(onClick = { error = "" }) { Text("OK") } },
        title = { Text("Server unreachable") },
        text = { Text("The Faragram server is not reachable yet. You can explore the full app in offline Demo mode.") })
}

@Composable
fun LoginScreen(prefs: android.content.SharedPreferences, onError: (String) -> Unit, onDemo: () -> Unit, onDone: (User) -> Unit) {
    // Telegram-style: phone -> code (SMS auto-read + manual) -> invite (new only) -> profile.
    // No server URL anywhere: own VPS address is baked in at build time.
    val ctx = LocalContext.current
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf("") }
    var firstName by remember { mutableStateOf("") }
    var lastName by remember { mutableStateOf("") }
    var photoB64 by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableIntStateOf(0) } // 0 phone 1 code 2 invite 3 profile
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            try {
                val bytes = ctx.contentResolver.openInputStream(uri)?.readBytes()
                if (bytes != null && bytes.size <= 2_000_000)
                    photoB64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            } catch (_: Exception) {}
        }
    }
    // SMS Retriever auto-read: fills code and advances automatically, manual entry also works.
    DisposableEffect(step) {
        if (step != 1) return@DisposableEffect onDispose {}
        try { SmsRetriever.getClient(ctx).startSmsRetriever() } catch (_: Exception) {}
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.action != SmsRetriever.SMS_RETRIEVED_ACTION) return
                val status = intent.getParcelableExtra<Status>(SmsRetriever.EXTRA_STATUS)
                if (status?.statusCode == CommonStatusCodes.SUCCESS) {
                    val msg = intent.getStringExtra(SmsRetriever.EXTRA_SMS_MESSAGE) ?: ""
                    Regex("\\b\\d{5}\\b").find(msg)?.let { code = it.value }
                }
            }
        }
        ctx.registerReceiver(receiver, IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION),
            Context.RECEIVER_EXPORTED)
        onDispose { try { ctx.unregisterReceiver(receiver) } catch (_: Exception) {} }
    }
    fun finish(r: JSONObject) {
        Api.token = r.optString("token")
        prefs.edit().putString("token", Api.token).apply()
        onDone(parseUser(r.getJSONObject("user")))
    }
    fun submit() {
        busy = true
        scope.launch {
            try {
                when (step) {
                    0 -> {
                        val r = JSONObject(Api.call("POST", "/auth/request-otp",
                            JSONObject().put("phone", phone)))
                        if (r.has("dev_code")) code = r.optString("dev_code")
                        step = 1
                    }
                    1 -> {
                        val r = JSONObject(Api.call("POST", "/auth/verify-otp",
                            JSONObject().put("phone", phone).put("code", code)))
                        if (r.optBoolean("needs_invite")) {
                            pending = r.optString("pending_token"); step = 2
                        } else if (r.optBoolean("needs_profile")) {
                            Api.token = r.optString("token")
                            prefs.edit().putString("token", Api.token).apply(); step = 3
                        } else finish(r)
                    }
                    2 -> step = 3 // invite collected, profile next, both sent together
                    else -> {
                        val body = JSONObject().put("first_name", firstName.trim())
                            .put("last_name", lastName.trim())
                        if (photoB64 != null) body.put("photo_base64", photoB64)
                        if (pending.isNotEmpty()) {
                            body.put("pending_token", pending).put("invite_code", invite.trim())
                            finish(JSONObject(Api.call("POST", "/auth/complete-signup", body)))
                        } else {
                            val r = JSONObject(Api.call("POST", "/me/profile", body))
                            onDone(parseUser(r))
                        }
                    }
                }
            } catch (e: Exception) {
                if ((e.message ?: "").contains("invite_required")) { step = 2 }
                onError(e.message ?: "Network error")
            }
            busy = false
        }
    }
    LaunchedEffect(code) { if (step == 1 && code.length == 5 && !busy) submit() }
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Brush.linearGradient(if (isDark()) listOf(Color(0xFF0E1621), Color(0xFF1D2733), Color(0xFF6D5DF6)) else listOf(Color(0xFFC1165E), Color(0xFF6D5DF6), Color(0xFF7B6CFF)))), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_foreground), "Faragram logo", tint = Color.Unspecified, modifier = Modifier.size(96.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("Faragram", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(when (step) {
            0 -> "Enter your phone number"
            1 -> "Enter the verification code sent to $phone"
            2 -> "Enter your invite code"
            else -> "Your profile"
        }, color = Color.Gray)
        Spacer(Modifier.height(24.dp))
        when (step) {
            0 -> OutlinedTextField(phone, { phone = it.filter { ch -> ch.isDigit() || ch == '+' } },
                label = { Text("Phone number") }, placeholder = { Text("+98 912 345 6789") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            1 -> OutlinedTextField(code, { code = it.filter { ch -> ch.isDigit() }.take(5) },
                label = { Text("Verification code") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            2 -> OutlinedTextField(invite, { invite = it },
                label = { Text("Invite code") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            else -> {
                Avatar(firstName.ifEmpty { "?" }, 88)
                TextButton(onClick = { photoPicker.launch("image/*") }) {
                    Text(if (photoB64 == null) "Add photo (optional)" else "Photo selected")
                }
                OutlinedTextField(firstName, { firstName = it },
                    label = { Text("First name (required)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(lastName, { lastName = it },
                    label = { Text("Last name (optional)") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = { submit() }, modifier = Modifier.fillMaxWidth().height(52.dp),
            enabled = !busy && when (step) {
                0 -> phone.length >= 10; 1 -> code.length == 5
                2 -> invite.isNotBlank(); else -> firstName.isNotBlank()
            }) {
            Text(when (step) { 0 -> "Next"; 1 -> "Verify"; 2 -> "Next"; else -> "Start chatting" },
                fontSize = 17.sp)
        }
        if (step > 0) TextButton(onClick = { step-- }) { Text("Back") }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onDemo, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Try Demo (offline, no server)", fontSize = 16.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(me: User, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var chats by remember { mutableStateOf<List<ChatItem>>(emptyList()) }
    var contacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var openChat by remember { mutableStateOf<ChatItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showGroup by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun loadChats() {
        val arr = JSONArray(Api.call("GET", "/chats"))
        chats = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val lastMsg = if (o.isNull("last_message")) null else o.getJSONObject("last_message")
            val peer = o.optJSONArray("members")?.optJSONObject(0)
            ChatItem(o.optInt("id"), o.optString("kind"), o.optString("title"),
                when {
                    lastMsg == null -> ""
                    lastMsg.optBoolean("encrypted") -> "\uD83D\uDD12 Encrypted message"
                    else -> lastMsg.optString("body")
                },
                o.optInt("unread"),
                lastMsg?.optString("created_at")?.substringAfter("T")?.take(5) ?: "",
                peer?.optInt("id") ?: 0,
                if (peer == null || peer.isNull("public_key")) null else peer.optString("public_key"),
                peer?.optBoolean("is_online") ?: false, o.optBoolean("muted"), o.optBoolean("pinned"))
        }
    }
    suspend fun loadContacts() {
        val arr = JSONArray(Api.call("GET", "/contacts"))
        contacts = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ContactItem(o.optInt("id"), o.optString("phone"), o.optString("name"),
                if (o.isNull("user")) null else parseUser(o.getJSONObject("user")))
        }
    }
    LaunchedEffect(Unit) {
        try { loadChats(); loadContacts() } catch (e: Exception) { error = e.message ?: "" }
        if (!Demo.enabled) Api.ws { scope.launch { try { loadChats() } catch (_: Exception) {} } }
    }
    if (openChat != null) {
        val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
        AnimatedScreen(openChat!!.id) {
            if (wide) Row(Modifier.fillMaxSize()) {
                // Tablet / foldable / landscape two-pane: list + conversation
                Column(Modifier.width(360.dp).fillMaxHeight()) {
                    Text("Faragram", fontWeight = FontWeight.Bold, color = AccentText, fontSize = 20.sp,
                        modifier = Modifier.padding(16.dp))
                    LazyColumn { items(count = chats.size, key = { chats[it].id }) { index -> val c = chats[index]
                        Row(Modifier.fillMaxWidth().pressScale { openChat = c }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.title, 44, c.peerOnline); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) { Text(c.title, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(c.last, color = SecondaryText, fontSize = 13.sp, maxLines = 1) }
                            if (c.unread > 0) Badge(containerColor = UnreadGreen) { Text(c.unread.toString(), color = Color.White) }
                        } } }
                }
                VerticalDivider()
                Box(Modifier.weight(1f)) { ChatScreen(me, openChat!!) { openChat = null } }
            } else ChatScreen(me, openChat!!) { openChat = null; scope.launch { try { loadChats() } catch (_: Exception) {} } }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
        AnimatedScreen(tab, Modifier.fillMaxSize().glassSource()
            .padding(top = 72.dp)) { tab ->
            when (tab) {
                0 -> Column {
                        var folder by remember { mutableStateOf("All") }
                        TextField(query, { query = it },
                            placeholder = { Text("Search", color = SecondaryText) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = SecondaryText) },
                            singleLine = true, shape = RoundedCornerShape(999.dp),
                            colors = TextFieldDefaults.colors(focusedContainerColor = if (isDark()) Color(0xFF232E3B) else SearchFill,
                                unfocusedContainerColor = if (isDark()) Color(0xFF232E3B) else SearchFill, focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent),
                            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp, vertical = 4.dp))
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(999.dp)).background(MaterialTheme.colorScheme.surface)
                            .padding(3.dp)) {
                            for (f in listOf("All", "Personal", "Groups")) {
                                Box(Modifier.height(28.dp).clip(RoundedCornerShape(999.dp))
                                    .background(if (folder == f) (if (isDark()) Color(0xFF2B5278) else FolderPill) else Color.Transparent)
                                    .pressScale { folder = f }.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center) {
                                    Text(f, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        color = if (folder == f) Color(0xFF298ACF) else SecondaryText)
                                }
                            }
                        }
                        val visible = chats.filter { (folder == "All" ||
                            (folder == "Groups" && it.kind == "group") ||
                            (folder == "Personal" && it.kind != "group")) &&
                            (query.isBlank() || it.title.contains(query, true) || it.last.contains(query, true)) }
                        if (visible.isEmpty()) Empty("No chats yet. Start from Contacts.")
                        else LazyColumn {
                        items(count = visible.size, key = { visible[it].id }) { index -> val c = visible[index]
                            Row(Modifier.animateItem().fillMaxWidth().pressScale { openChat = c }.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.title, online = c.peerOnline)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(c.title, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                                            modifier = Modifier.weight(1f, fill = false), maxLines = 1)
                                        if (c.pinnedChat) { Spacer(Modifier.width(4.dp))
                                            Icon(Icons.Default.PushPin, "Pinned", tint = SecondaryText, modifier = Modifier.size(14.dp)) }
                                        if (c.muted) { Spacer(Modifier.width(4.dp))
                                            Icon(Icons.Default.NotificationsOff, "Muted", tint = SecondaryText, modifier = Modifier.size(14.dp)) }
                                        if (c.peerKey != null) {
                                            Spacer(Modifier.width(4.dp))
                                            Icon(Icons.Default.Lock, "End-to-end encrypted",
                                                tint = Blue, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                    Text(c.last, color = SecondaryText, fontSize = 14.sp, maxLines = 1)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    if (c.lastTime.isNotEmpty()) Text(c.lastTime,
                                        color = if (c.unread > 0) UnreadGreen else Color.Gray, fontSize = 12.sp)
                                    if (c.unread > 0) Badge(containerColor = if (c.muted) Color(0xFFB9C0C7) else UnreadGreen) {
                                        Text(c.unread.toString(), color = Color.White) }
                                }
                            }
                            HorizontalDivider(color = Color(0xFFEEEEEE), modifier = Modifier.padding(start = 78.dp))
                        }
                        }
                     }
                1 -> if (contacts.isEmpty()) Empty("No contacts yet. Add one with the button above.")
                     else LazyColumn {
                        items(count = contacts.size, key = { contacts[it].id }) { index -> val c = contacts[index]
                            Row(Modifier.animateItem().fillMaxWidth().pressScale {
                                scope.launch {
                                    try {
                                        if (c.user == null) { error = "This contact is not on Faragram yet"; return@launch }
                                        val o = JSONObject(Api.call("POST", "/chats/direct",
                                            JSONObject().put("user_id", c.user.id)))
                                        openChat = ChatItem(o.optInt("id"), o.optString("kind"),
                                            o.optString("title"), "", 0)
                                    } catch (e: Exception) { error = e.message ?: "" }
                                }
                            }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.name.ifEmpty { c.phone })
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(c.name.ifEmpty { c.phone }, fontWeight = FontWeight.Bold)
                                    Text(if (c.user != null) "On Faragram" else c.phone,
                                        color = if (c.user != null) Blue else Color.Gray)
                                }
                                Spacer(Modifier.weight(1f))
                                if (c.user != null) IconButton(onClick = {
                                    scope.launch {
                                        try {
                                            val o = JSONObject(Api.call("POST", "/chats/direct",
                                                JSONObject().put("user_id", c.user.id).put("secret", true)))
                                            val peer = o.optJSONArray("members")?.optJSONObject(0)
                                            openChat = ChatItem(o.optInt("id"), "secret",
                                                o.optString("title"), "", 0, peerId = c.user.id,
                                                peerKey = if (peer == null || peer.isNull("public_key")) null else peer.optString("public_key"))
                                        } catch (e: Exception) { error = e.message ?: "" }
                                    }
                                }) { Icon(Icons.Default.Lock, "Secret chat", tint = Blue) }
                            }
                            HorizontalDivider(color = Color(0xFFEEEEEE))
                        }
                     }
                2 -> SettingsScreen(me, onLogout)
                else -> ProfileScreen(me, onLogout)
            }
        }
        // floating glass header
        GlassSurface(Modifier.align(Alignment.TopCenter).fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp).height(56.dp),
            RoundedCornerShape(999.dp), tintAlpha = 0.55f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (Demo.enabled) "Faragram Demo" else "Faragram",
                    fontWeight = FontWeight.Bold, color = AccentText, fontSize = 20.sp,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { showGroup = true }) {
                    Icon(Icons.Default.GroupAdd, "New group", tint = AccentText) }
                var overflow by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { overflow = true }) {
                        Icon(Icons.Default.MoreVert, "More", tint = AccentText) }
                    DropdownMenu(overflow, { overflow = false }) {
                        DropdownMenuItem(text = { Text("New Group") },
                            onClick = { overflow = false; showGroup = true })
                        DropdownMenuItem(text = { Text("New Contact") },
                            onClick = { overflow = false; showAdd = true })
                        DropdownMenuItem(text = { Text("Saved Messages") },
                            onClick = { overflow = false; tab = 2 })
                        DropdownMenuItem(text = { Text("Night Mode") },
                            onClick = { overflow = false
                                val ctx2 = ctx
                                Prefs.setStr(ctx2, "theme",
                                    if (Prefs.str(ctx2, "theme", "system") == "dark") "light" else "dark") })
                    }
                }
            }
        }
        // FAB above the glass bar
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 96.dp)) {
            FabEnter(tab == 0) {
                FloatingActionButton(onClick = { tab = 1 }, containerColor = Blue,
                    modifier = Modifier.size(56.dp), shape = CircleShape) {
                    Icon(Icons.Default.Edit, "New message", tint = Color.White) }
            }
        }
        // liquid glass bottom navigation with spring indicator
        GlassBottomNav(
            items = listOf(
                NavItem(Icons.Default.Chat, "Chats", chats.sumOf { it.unread }),
                NavItem(Icons.Default.Contacts, "Contacts"),
                NavItem(Icons.Default.Settings, "Settings"),
                NavItem(Icons.Default.Person, "Profile")),
            selected = tab, onSelect = { tab = it },
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp))
    }
    if (showAdd) {
        var phone by remember { mutableStateOf("") }; var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showAdd = false },
            title = { Text("Add contact") },
            text = { Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone number") })
            } },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    try {
                        Api.call("POST", "/contacts", JSONObject().put("phone", phone).put("name", name))
                        loadContacts(); showAdd = false; tab = 1
                    } catch (e: Exception) { error = e.message ?: "" }
                }
            }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } })
    }
    if (showGroup) {
        var title by remember { mutableStateOf("") }
        val selected = remember { mutableStateListOf<Int>() }
        AlertDialog(onDismissRequest = { showGroup = false },
            title = { Text("New group") },
            text = { Column {
                OutlinedTextField(title, { title = it }, label = { Text("Group name") })
                for (c in contacts.filter { it.user != null }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.user!!.id in selected, { on ->
                            if (on) selected.add(c.user.id) else selected.remove(c.user.id)
                        })
                        Text(c.name.ifEmpty { c.phone })
                    }
                }
            } },
            confirmButton = { TextButton(onClick = {
                scope.launch {
                    try {
                        val ids = JSONArray(); selected.forEach { ids.put(it) }
                        Api.call("POST", "/chats/group", JSONObject().put("title", title).put("member_ids", ids))
                        loadChats(); showGroup = false; tab = 0
                    } catch (e: Exception) { error = e.message ?: "" }
                }
            }) { Text("Create group") } },
            dismissButton = { TextButton(onClick = { showGroup = false }) { Text("Cancel") } })
    }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" },
        confirmButton = { TextButton(onClick = { error = "" }) { Text("OK") } },
        text = { Text(error) })
}

@Composable
fun Empty(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = Color.Gray)
    }
}


/** Telegram-style formatting: **bold** __italic__ `mono` ||spoiler|| ~~strike~~ */
@Composable
fun FormattedText(text: String, fontSize: Int, color: Color) {
    var spoilerShown by remember(text) { mutableStateOf(false) }
    val annotated = remember(text, spoilerShown) {
        androidx.compose.ui.text.buildAnnotatedString {
            var i = 0
            fun span(marker: String, style: androidx.compose.ui.text.SpanStyle): Boolean {
                if (!text.startsWith(marker, i)) return false
                val end = text.indexOf(marker, i + marker.length)
                if (end < 0) return false
                pushStyle(style); append(text.substring(i + marker.length, end)); pop()
                i = end + marker.length; return true
            }
            while (i < text.length) {
                when {
                    span("**", androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)) -> {}
                    span("__", androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) -> {}
                    span("~~", androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)) -> {}
                    span("`", androidx.compose.ui.text.SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        background = Color.Gray.copy(alpha = 0.18f))) -> {}
                    text.startsWith("||", i) -> {
                        val end = text.indexOf("||", i + 2)
                        if (end < 0) { append(text[i]); i++ } else {
                            pushStyle(androidx.compose.ui.text.SpanStyle(
                                background = if (spoilerShown) Color.Transparent else Color.Gray,
                                color = if (spoilerShown) color else Color.Transparent))
                            append(text.substring(i + 2, end)); pop(); i = end + 2
                        }
                    }
                    else -> { append(text[i]); i++ }
                }
            }
        }
    }
    Text(annotated, fontSize = fontSize.sp, lineHeight = (fontSize + 4).sp, color = color,
        modifier = Modifier.clickable { spoilerShown = !spoilerShown })
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(me: User, chat: ChatItem, onBack: () -> Unit) {
    var msgs by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var input by remember { mutableStateOf("") }
    var destruct by remember { mutableIntStateOf(if (chat.kind == "secret") 60 else 0) }
    var schedule by remember { mutableIntStateOf(0) }
    var typing by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<Msg?>(null) }
    var replyTo by remember { mutableStateOf<Msg?>(null) }
    var editing by remember { mutableStateOf<Msg?>(null) }
    var searchQ by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val ctx = LocalContext.current
    suspend fun load() {
        val arr = JSONArray(Api.call("GET", "/chats/${chat.id}/messages?limit=100"))
        msgs = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val enc = o.optBoolean("encrypted")
            val body = if (enc && chat.peerKey != null)
                E2ee.decrypt(ctx, chat.peerKey, chat.id, o.optString("body"), o.optString("nonce"))
                    ?: "\uD83D\uDD12 Encrypted message"
            else o.optString("body")
            val ro=o.optJSONObject("reactions"); val reacts=if(ro==null)"" else ro.keys().asSequence().joinToString(" "){k->"$k ${ro.optInt(k)}"}
            val po=o.optJSONArray("poll_options"); val vo=o.optJSONObject("poll_votes")
            Msg(o.optInt("id"), o.optInt("sender_id"), o.optString("sender_name"),
                body, o.optString("created_at").substringAfter("T").take(5), enc, reacts,
                o.optBoolean("pinned"), o.optBoolean("edited"), o.optString("forwarded_from"),
                o.optString("kind","text"), if(po==null)emptyList() else List(po.length()){po.optString(it)},
                if(vo==null)emptyMap() else vo.keys().asSequence().associate{it.toInt() to vo.optInt(it)},
                if(o.isNull("reply_to_id"))null else o.optInt("reply_to_id"))
        }
        Api.call("POST", "/chats/${chat.id}/read")
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
    }
    LaunchedEffect(chat.id) {
        try {
            val q = org.json.JSONArray(Prefs.str(ctx, "outbox", "[]"))
            val keep = org.json.JSONArray()
            for (i in 0 until q.length()) {
                val item = q.getJSONObject(i)
                try { Api.call("POST", "/chats/${item.optInt("chat_id")}/messages",
                    item.getJSONObject("payload")) } catch (_: Exception) { keep.put(item) }
            }
            Prefs.setStr(ctx, "outbox", keep.toString())
        } catch (_: Exception) {}
        try { load() } catch (_: Exception) {}
        if (!Demo.enabled) Api.ws { ev ->
            if (ev.optString("type") == "message" &&
                ev.optJSONObject("message")?.optInt("chat_id") == chat.id)
                scope.launch { try { load() } catch (_: Exception) {} }
        }
    }
    Scaffold(
        topBar = {
          GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
              RoundedCornerShape(999.dp), tintAlpha = 0.55f) {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(chat.title, 40, online = chat.peerOnline); Spacer(Modifier.width(10.dp))
                    Column {
                        Text(chat.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        if (typing) TypingDots(AccentText) else Text(when {
                                chat.kind == "group" -> "group"
                                chat.peerOnline -> "online"
                                chat.kind == "secret" -> "secret chat, end-to-end encrypted"
                                chat.peerKey != null -> "end-to-end encrypted"
                                else -> "last seen recently"
                            }, fontSize = 12.sp, color = if (chat.peerOnline) AccentText else SecondaryText)
                    }
                } },
                navigationIcon = { IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = AccentText) } },
                actions = { IconButton(onClick={showSearch=!showSearch}){Icon(Icons.Default.Search,null)}
                    IconButton(onClick={ scope.launch{ try{Api.call("PATCH","/chats/${chat.id}/state",JSONObject().put("muted",true))}catch(_:Exception){} } }){Icon(Icons.Default.NotificationsOff,null)} },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, titleContentColor = MaterialTheme.colorScheme.onSurface)) }
        },
        bottomBar = {
            Column {
            if (showSearch) TextField(searchQ,{searchQ=it},placeholder={Text("Search in chat")},modifier=Modifier.fillMaxWidth().padding(horizontal=12.dp),singleLine=true)
            replyTo?.let{ r-> Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                Text("Reply: ${r.body.take(60)}",Modifier.weight(1f),fontSize=13.sp,color=AccentText)
                IconButton(onClick={replyTo=null}){Icon(Icons.Default.Close,null)} } }
            editing?.let{ Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                Text("Editing message",Modifier.weight(1f),fontSize=13.sp,color=AccentText)
                IconButton(onClick={editing=null;input=""}){Icon(Icons.Default.Close,null)} } }
            Row(Modifier.padding(horizontal = 12.dp)) {
                FilterChip(destruct > 0, {
                    destruct = when (destruct) { 0 -> 5; 5 -> 60; 60 -> 3600; 3600 -> 86400; else -> 0 }
                }, label = { Text(if (destruct == 0) "Self-destruct: off" else "Self-destruct: ${destruct}s") })
                Spacer(Modifier.width(8.dp))
                FilterChip(false,{ scope.launch{ try{Api.call("POST","/chats/${chat.id}/polls",JSONObject().put("question","Poll").put("options",JSONArray().put("Yes").put("No")));load()}catch(_:Exception){} } },label={Text("Poll")})
                Spacer(Modifier.width(8.dp))
                FilterChip(schedule > 0, { schedule = if (schedule == 0) 3600 else 0 },
                    label = { Text(if (schedule == 0) "Schedule" else "In 1h") })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom) {
                GlassSurface(Modifier.weight(1f), RoundedCornerShape(24.dp)) {
                TextField(input, { input = it }, placeholder = { Text("Message", color = SecondaryText) },
                    leadingIcon = { Icon(Icons.Default.EmojiEmotions, null, tint = SecondaryText) },
                    trailingIcon = { Icon(Icons.Default.AttachFile, "Attach", tint = SecondaryText) },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent),
                    modifier = Modifier.fillMaxWidth(), maxLines = 4)
                }
                Spacer(Modifier.width(8.dp))
                FloatingActionButton(onClick = {
                    val body = input.trim(); if (body.isEmpty()) return@FloatingActionButton
                    input = ""
                    scope.launch {
                        try {
                            if (editing != null) { Api.call("PATCH","/chats/${chat.id}/messages/${editing!!.id}",JSONObject().put("body",body)); editing=null; load(); return@launch }
                            val payload = if ((chat.kind == "direct" || chat.kind == "secret") && chat.peerKey != null) {
                                val (ct, nonce) = E2ee.encrypt(ctx, chat.peerKey, chat.id, body)
                                JSONObject().put("body", ct).put("encrypted", true).put("nonce", nonce)
                            } else JSONObject().put("body", body)
                            replyTo?.let{ payload.put("reply_to_id",it.id) }; replyTo=null
                            if (destruct > 0) payload.put("destruct_seconds", destruct)
                            if (schedule > 0) payload.put("schedule_seconds", schedule)
                            try {
                                Api.call("POST", "/chats/${chat.id}/messages", payload)
                            } catch (_: Exception) {
                                // Offline-friendly: queue locally, retry on next chat open.
                                val q = org.json.JSONArray(Prefs.str(ctx, "outbox", "[]"))
                                q.put(JSONObject().put("chat_id", chat.id).put("payload", payload))
                                Prefs.setStr(ctx, "outbox", q.toString())
                            }
                            load()
                            if (Demo.enabled) { typing = true; delay(1400); typing = false; load() }
                        } catch (_: Exception) { input = body }
                    }
                }, containerColor = Blue, shape = CircleShape) {
                    androidx.compose.animation.AnimatedContent(input.isBlank(), label = "sendMic") { blank ->
                        Icon(if (blank) Icons.Default.Mic else Icons.AutoMirrored.Filled.Send,
                            if (blank) "Voice message" else "Send", tint = Color.White)
                    }
                }
            }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().glassSource()) { ChatWallpaper()
        if (Prefs.snowEnabled(ctx)) SnowOverlay()
        Column {
        msgs.firstOrNull{it.pinned}?.let{ pm-> Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp).clip(RoundedCornerShape(14.dp)).background(if (isDark()) Color(0xFF232E3B).copy(alpha=0.85f) else Color.White.copy(alpha=0.85f)).padding(horizontal=14.dp,vertical=8.dp)){
            Icon(Icons.Default.PushPin,null,tint=AccentText,modifier=Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
            Text("Pinned: ${pm.body.take(80)}",fontSize=13.sp) } }
        if (msgs.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(top = 6.dp),
            contentAlignment = Alignment.Center) {
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 12.dp, vertical = 4.dp)) {
                Text("Today", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        val visibleMsgs = msgs.filter{searchQ.isBlank()||it.body.contains(searchQ,true)}
        val br = Prefs.int(ctx, "bubble_radius", 17).dp
        val tail = (br.value * 0.35f).dp
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp)) {
            items(count = visibleMsgs.size, key = { visibleMsgs[it].id }) { index -> val m = visibleMsgs[index]
                val mine = m.senderId == me.id
                Row(Modifier.animateItem().messageEnter(mine, m.id).fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    val dark = isDark()
                    UiState.version
                    Column(Modifier.widthIn(max = if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp>=840) 560.dp else 320.dp)
                        .shadow(1.dp, if (mine) RoundedCornerShape(br, br, tail, br)
                              else RoundedCornerShape(br, br, br, tail))
                        .clip(if (mine) RoundedCornerShape(br, br, tail, br)
                              else RoundedCornerShape(br, br, br, tail))
                        .combinedClickable(onClick={},onLongClick={menuFor=m})
                        .background(if (mine) (if (dark) BubbleMeDark else BubbleMe)
                                    else (if (dark) BubbleInDark else Color.White))
                        .padding(horizontal = 11.dp, vertical = 7.dp)) {
                        if (!mine && chat.kind == "group")
                            Text(m.senderName, color = Blue, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold)
                        if(m.forwardedFrom.isNotEmpty()) Text("Forwarded from ${m.forwardedFrom}",color=AccentText,fontSize=12.sp)
                        if(m.replyTo!=null) Text("↩ Reply",color=AccentText,fontSize=12.sp)
                        FormattedText(m.body, Prefs.int(ctx, "text_size", 16),
                            if (isDark()) Color(0xFFE9EEF4) else Color(0xFF1A1D21))
                        if(m.kind=="poll") for ((idx,opt) in m.pollOptions.withIndex()){
                            val total=m.pollVotes.values.sum().coerceAtLeast(1)
                            OutlinedButton(onClick={scope.launch{try{Api.call("POST","/chats/${chat.id}/messages/${m.id}/vote",JSONObject().put("option_index",idx));load()}catch(_:Exception){}}},
                                modifier=Modifier.fillMaxWidth()){Text("$opt · ${m.pollVotes[idx]?:0} (${(m.pollVotes[idx]?:0)*100/total}%)")} }
                        if(m.reactions.isNotEmpty()) Text(m.reactions,fontSize=14.sp)
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            if(m.edited) Text("edited ",color=SecondaryText,fontSize=11.sp)
                            if(m.pinned) Icon(Icons.Default.PushPin,null,tint=AccentText,modifier=Modifier.size(11.dp))
                            if (m.encrypted) Icon(Icons.Default.Lock, null, tint = Color.Gray,
                                modifier = Modifier.size(11.dp))
                            Text(m.time, color = if (mine) TickBlue else SecondaryText, fontSize = 11.sp)
                            if (mine) Text(" \u2713\u2713", color = TickBlue, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            if (typing) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Box(Modifier.clip(RoundedCornerShape(br, br, br, tail))
                        .background(Color.White).padding(horizontal = 12.dp, vertical = 9.dp)) { TypingDots() }
                }
            }
        }
        }
        }
    }
    menuFor?.let{ m->
        AlertDialog(onDismissRequest={menuFor=null},title={Text("Message")},text={Column{
            for (row in listOf("❤️","👍","😂","🔥").chunked(4)) { Row { for (e in row) {
                TextButton(onClick={menuFor=null;scope.launch{try{Api.call("POST","/chats/${chat.id}/messages/${m.id}/reactions",JSONObject().put("emoji",e));load()}catch(_:Exception){}}}){Text(e,fontSize=22.sp)}}}}
            TextButton(onClick={replyTo=m;menuFor=null}){Text("Reply")}
            TextButton(onClick={menuFor=null;scope.launch{try{Api.call("POST","/chats/${chat.id}/messages/${m.id}/pin");load()}catch(_:Exception){}}}){Text(if(m.pinned)"Unpin" else "Pin")}
            TextButton(onClick={menuFor=null;scope.launch{try{val sv=JSONObject(Api.call("POST","/chats/saved"));Api.call("POST","/chats/${chat.id}/messages/${m.id}/forward",JSONObject().put("to_chat_id",sv.optInt("id")))}catch(_:Exception){}}}){Text("Forward to Saved Messages")}
            if(m.senderId==me.id && !m.encrypted){
                TextButton(onClick={editing=m;input=m.body;menuFor=null}){Text("Edit")}
                TextButton(onClick={menuFor=null;scope.launch{try{Api.call("DELETE","/chats/${chat.id}/messages/${m.id}");load()}catch(_:Exception){}}}){Text("Delete",color=Color.Red)}
            }
        }},confirmButton={TextButton(onClick={menuFor=null}){Text("Close")}})
    }
}
