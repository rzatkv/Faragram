package com.faragram.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

@Composable fun GlassSurface(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(999.dp),
    content: @Composable BoxScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    Box(modifier.shadow(10.dp, shape).clip(shape)
        .background(if (dark) GlassDark else GlassLight)
        .border(1.dp, Color.White.copy(alpha = if (dark) 0.14f else 0.65f), shape), content = content)
}

@Composable fun ChatWallpaper() {
    val dark = isSystemInDarkTheme()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        if (dark) listOf(Color(0xFF0E1621), Color(0xFF17212B), Color(0xFF1D2733))
        else listOf(Color(0xFFB7D8A8), Color(0xFF90BB8A), Color(0xFF7FB069))))) {
        Canvas(Modifier.fillMaxSize()) {
            val step = 72f
            var y = 24f; var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) 28f else 64f
                while (x < size.width) {
                    drawCircle(Color.White.copy(alpha = if (dark) 0.05f else 0.13f), 7f, androidx.compose.ui.geometry.Offset(x, y))
                    drawCircle(Color.White.copy(alpha = if (dark) 0.04f else 0.10f), 3f, androidx.compose.ui.geometry.Offset(x + 18f, y + 14f))
                    x += step
                }
                y += step; row++
            }
        }
    }
}

data class User(val id: Int, val phone: String, val name: String, val username: String?)
data class ChatItem(val id: Int, val kind: String, val title: String, val last: String, val unread: Int,
                    val lastTime: String = "", val peerId: Int = 0, val peerKey: String? = null,
                    val peerOnline: Boolean = false)
data class Msg(val id: Int, val senderId: Int, val senderName: String, val body: String, val time: String, val encrypted: Boolean = false)
data class ContactItem(val id: Int, val phone: String, val name: String, val user: User?)

object Api {
    private val client = OkHttpClient()
    var base = "http://10.0.2.2:8000"
    var token = ""
    suspend fun call(method: String, path: String, body: JSONObject? = null): String = withContext(Dispatchers.IO) {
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
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme(primary = Blue, background = DarkPage, surface = DarkPage) else lightColorScheme(primary = Blue, background = Color.White, surface = Color.White)) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { App() } }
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
        Api.base = prefs.getString("base", Api.base)!!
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
    if (me == null) {
        LoginScreen(prefs, onError = { error = it }) { user -> me = user }
    } else {
        HomeScreen(me!!, onLogout = {
            Api.token = ""; prefs.edit().remove("token").apply(); me = null
        })
    }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" },
        confirmButton = { TextButton(onClick = { error = "" }) { Text("OK") } },
        title = { Text("Error") }, text = { Text(error) })
}

@Composable
fun LoginScreen(prefs: android.content.SharedPreferences, onError: (String) -> Unit, onDone: (User) -> Unit) {
    var base by remember { mutableStateOf(prefs.getString("base", "http://10.0.2.2:8000")!!) }
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf("") }
    var step by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Blue), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Send, null, tint = Color.White, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text("Faragram", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text(if (step == 0) "Enter your phone number" else "Enter the verification code",
            color = Color.Gray)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(base, { base = it }, label = { Text("Server address") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(10.dp))
        if (step == 0) {
            OutlinedTextField(name, { name = it }, label = { Text("Name (optional)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(phone, { phone = it }, label = { Text("Phone number") },
                placeholder = { Text("09123456789") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(invite, { invite = it }, label = { Text("Invite code (new users)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        } else {
            OutlinedTextField(code, { code = it }, label = { Text("Verification code") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = {
            busy = true; Api.base = base.trim()
            prefs.edit().putString("base", Api.base).apply()
            scope.launch {
                try {
                    if (step == 0) {
                        val r = JSONObject(Api.call("POST", "/auth/request-otp", JSONObject().put("phone", phone).put("invite_code", invite.trim())))
                        if (r.has("dev_code")) code = r.optString("dev_code")
                        step = 1
                    } else {
                        val r = JSONObject(Api.call("POST", "/auth/verify-otp",
                            JSONObject().put("phone", phone).put("code", code).put("name", name)))
                        Api.token = r.optString("token")
                        prefs.edit().putString("token", Api.token).apply()
                        onDone(parseUser(r.getJSONObject("user")))
                    }
                } catch (e: Exception) { onError(e.message ?: "Network error") }
                busy = false
            }
        }, modifier = Modifier.fillMaxWidth().height(52.dp), enabled = !busy) {
            Text(if (step == 0) "Get code" else "Log in", fontSize = 17.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(me: User, onLogout: () -> Unit) {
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
                peer?.optBoolean("is_online") ?: false)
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
        Api.ws { scope.launch { try { loadChats() } catch (_: Exception) {} } }
    }
    if (openChat != null) {
        ChatScreen(me, openChat!!) { openChat = null; scope.launch { try { loadChats() } catch (_: Exception) {} } }
        return
    }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Faragram", fontWeight = FontWeight.Bold, color = AccentText, fontSize = 20.sp) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                actions = {
                    IconButton(onClick = { showGroup = true }) { Icon(Icons.Default.GroupAdd, null, tint = AccentText) }
                    IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.PersonAdd, null, tint = AccentText) }
                })
        },
        floatingActionButton = {
            if (tab == 0) FloatingActionButton(onClick = { tab = 1 }, containerColor = Blue, modifier = Modifier.size(56.dp).padding(bottom = 64.dp),
                shape = CircleShape) { Icon(Icons.Default.Edit, "New message", tint = Color.White) }
        },
        bottomBar = {
            GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp).height(55.dp)) {
                Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(Triple(0, Icons.Default.Chat, "Chats"), Triple(1, Icons.Default.Contacts, "Contacts"),
                        Triple(2, Icons.Default.Settings, "Settings")).forEach { (i, icon, label) ->
                        val sel = tab == i
                        Row(Modifier.weight(1f).height(43.dp).clip(RoundedCornerShape(999.dp))
                            .background(if (sel) SelectedPill else Color.Transparent)
                            .clickable { tab = i }, horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(icon, label, tint = if (sel) AccentText else SecondaryText, modifier = Modifier.size(21.dp))
                            if (sel) { Spacer(Modifier.width(5.dp)); Text(label, color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> Column {
                        var folder by remember { mutableStateOf("All") }
                        TextField(query, { query = it },
                            placeholder = { Text("Search", color = SecondaryText) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = SecondaryText) },
                            singleLine = true, shape = RoundedCornerShape(999.dp),
                            colors = TextFieldDefaults.colors(focusedContainerColor = SearchFill,
                                unfocusedContainerColor = SearchFill, focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent),
                            modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp, vertical = 4.dp))
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(999.dp)).background(MaterialTheme.colorScheme.surface)
                            .padding(3.dp)) {
                            listOf("All", "Personal", "Groups").forEach { f ->
                                Box(Modifier.height(28.dp).clip(RoundedCornerShape(999.dp))
                                    .background(if (folder == f) FolderPill else Color.Transparent)
                                    .clickable { folder = f }.padding(horizontal = 14.dp),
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
                        items(visible) { c ->
                            Row(Modifier.fillMaxWidth().clickable { openChat = c }.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.title, online = c.peerOnline)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(c.title, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                                            modifier = Modifier.weight(1f, fill = false), maxLines = 1)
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
                                    if (c.unread > 0) Badge(containerColor = UnreadGreen) {
                                        Text(c.unread.toString(), color = Color.White) }
                                }
                            }
                            HorizontalDivider(color = Color(0xFFEEEEEE), modifier = Modifier.padding(start = 78.dp))
                        }
                        }
                     }
                1 -> if (contacts.isEmpty()) Empty("No contacts yet. Add one with the button above.")
                     else LazyColumn {
                        items(contacts) { c ->
                            Row(Modifier.fillMaxWidth().clickable {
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
                            }
                            HorizontalDivider(color = Color(0xFFEEEEEE))
                        }
                     }
                else -> Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(me.name.ifEmpty { me.phone }, 88)
                    Spacer(Modifier.height(12.dp))
                    Text(me.name.ifEmpty { "No name" }, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(me.phone, color = Color.Gray)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, tint = Blue, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Direct chats are end-to-end encrypted", color = Color.Gray, fontSize = 13.sp)
                    }
                    Spacer(Modifier.height(24.dp))
                    OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
                        Text("Log out", color = Color.Red)
                    }
                }
            }
        }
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
                contacts.filter { it.user != null }.forEach { c ->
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(me: User, chat: ChatItem, onBack: () -> Unit) {
    var msgs by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var input by remember { mutableStateOf("") }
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
            Msg(o.optInt("id"), o.optInt("sender_id"), o.optString("sender_name"),
                body, o.optString("created_at").substringAfter("T").take(5), enc)
        }
        Api.call("POST", "/chats/${chat.id}/read")
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
    }
    LaunchedEffect(chat.id) {
        try { load() } catch (_: Exception) {}
        Api.ws { ev ->
            if (ev.optString("type") == "message" &&
                ev.optJSONObject("message")?.optInt("chat_id") == chat.id)
                scope.launch { try { load() } catch (_: Exception) {} }
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(chat.title, 40, online = chat.peerOnline); Spacer(Modifier.width(10.dp))
                    Column {
                        Text(chat.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text(when {
                                chat.kind == "group" -> "group"
                                chat.peerOnline -> "online"
                                chat.peerKey != null -> "end-to-end encrypted"
                                else -> "last seen recently"
                            }, fontSize = 12.sp, color = if (chat.peerOnline) AccentText else SecondaryText)
                    }
                } },
                navigationIcon = { IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color(0xFF1A1D21)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = GlassLight, titleContentColor = Color(0xFF1A1D21)))
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom) {
                GlassSurface(Modifier.weight(1f), RoundedCornerShape(24.dp)) {
                TextField(input, { input = it }, placeholder = { Text("Message", color = SecondaryText) },
                    leadingIcon = { Icon(Icons.Default.EmojiEmotions, null, tint = SecondaryText) },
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
                            val payload = if (chat.kind == "direct" && chat.peerKey != null) {
                                val (ct, nonce) = E2ee.encrypt(ctx, chat.peerKey, chat.id, body)
                                JSONObject().put("body", ct).put("encrypted", true).put("nonce", nonce)
                            } else JSONObject().put("body", body)
                            Api.call("POST", "/chats/${chat.id}/messages", payload)
                            load()
                        } catch (_: Exception) { input = body }
                    }
                }, containerColor = Blue, shape = CircleShape) {
                    Icon(Icons.AutoMirrored.Filled.Send, null, tint = Color.White)
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) { ChatWallpaper()
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()
            .padding(horizontal = 10.dp, vertical = 8.dp)) {
            items(msgs) { m ->
                val mine = m.senderId == me.id
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    val dark = isSystemInDarkTheme()
                    Column(Modifier.widthIn(max = 300.dp)
                        .shadow(1.dp, if (mine) RoundedCornerShape(17.dp, 17.dp, 6.dp, 17.dp)
                              else RoundedCornerShape(17.dp, 17.dp, 17.dp, 6.dp))
                        .clip(if (mine) RoundedCornerShape(17.dp, 17.dp, 6.dp, 17.dp)
                              else RoundedCornerShape(17.dp, 17.dp, 17.dp, 6.dp))
                        .background(if (mine) (if (dark) BubbleMeDark else BubbleMe)
                                    else (if (dark) BubbleInDark else Color.White))
                        .padding(horizontal = 11.dp, vertical = 7.dp)) {
                        if (!mine && chat.kind == "group")
                            Text(m.senderName, color = Blue, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold)
                        Text(m.body, fontSize = 16.sp, lineHeight = 20.sp, color = if (isSystemInDarkTheme()) Color(0xFFE9EEF4) else Color(0xFF1A1D21))
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            if (m.encrypted) Icon(Icons.Default.Lock, null, tint = Color.Gray,
                                modifier = Modifier.size(11.dp))
                            Text(m.time, color = if (mine) TickBlue else SecondaryText, fontSize = 11.sp)
                            if (mine) Text(" \u2713\u2713", color = TickBlue, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        }
    }
}
