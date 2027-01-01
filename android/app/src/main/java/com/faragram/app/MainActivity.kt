package com.faragram.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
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

val Blue = Color(0xFF229ED9)
val BubbleMe = Color(0xFFEFFDDE)
val ChatBg = Color(0xFFD9E2D0)
val TickBlue = Color(0xFF53BDEB)
val UnreadGreen = Color(0xFF0ACF83)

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
                MaterialTheme(colorScheme = lightColorScheme(primary = Blue)) { App() }
            }
        }
    }
}

@Composable
fun Avatar(name: String, size: Int = 52, online: Boolean = false) {
    val colors = listOf(0xFFE17076, 0xFF7BC862, 0xFF65AADD, 0xFFA695E7, 0xFFEE7AAE, 0xFF6EC9CB)
    Box(Modifier.size(size.dp).clip(CircleShape)
        .background(Color(colors[(name.hashCode().mod(colors.size))].toLong())),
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
            TopAppBar(title = { Text("Faragram", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Blue, titleContentColor = Color.White),
                actions = {
                    IconButton(onClick = { showGroup = true }) { Icon(Icons.Default.GroupAdd, null, tint = Color.White) }
                    IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.PersonAdd, null, tint = Color.White) }
                })
        },
        floatingActionButton = {
            if (tab == 0) FloatingActionButton(onClick = { tab = 1 }, containerColor = Blue,
                shape = CircleShape) { Icon(Icons.Default.Edit, "New message", tint = Color.White) }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Chat, null) },
                    label = { Text("Chats") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Contacts, null) },
                    label = { Text("Contacts") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Settings, null) },
                    label = { Text("Settings") })
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> Column {
                        OutlinedTextField(query, { query = it },
                            placeholder = { Text("Search") },
                            leadingIcon = { Icon(Icons.Default.Search, null) },
                            singleLine = true, shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
                        val visible = chats.filter { query.isBlank() ||
                            it.title.contains(query, true) || it.last.contains(query, true) }
                        if (visible.isEmpty()) Empty("No chats yet. Start from Contacts.")
                        else LazyColumn {
                        items(visible) { c ->
                            Row(Modifier.fillMaxWidth().clickable { openChat = c }.padding(14.dp),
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
                                    Text(c.last, color = Color.Gray, maxLines = 1)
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
                            }, fontSize = 12.sp, color = Color.White.copy(alpha = 0.85f))
                    }
                } },
                navigationIcon = { IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Blue, titleContentColor = Color.White))
        },
        bottomBar = {
            Row(Modifier.fillMaxWidth().background(Color.White).padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(input, { input = it }, placeholder = { Text("Message") },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(24.dp), maxLines = 4)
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
        LazyColumn(state = listState, modifier = Modifier.padding(pad).fillMaxSize().background(ChatBg)
            .padding(horizontal = 10.dp, vertical = 8.dp)) {
            items(msgs) { m ->
                val mine = m.senderId == me.id
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.widthIn(max = 290.dp)
                        .clip(if (mine) RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp)
                              else RoundedCornerShape(14.dp, 14.dp, 14.dp, 4.dp))
                        .background(if (mine) BubbleMe else Color.White)
                        .padding(horizontal = 10.dp, vertical = 7.dp)) {
                        if (!mine && chat.kind == "group")
                            Text(m.senderName, color = Blue, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold)
                        Text(m.body, fontSize = 16.sp)
                        Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                            if (m.encrypted) Icon(Icons.Default.Lock, null, tint = Color.Gray,
                                modifier = Modifier.size(11.dp))
                            Text(m.time, color = Color.Gray, fontSize = 11.sp)
                            if (mine) Text(" \u2713\u2713", color = TickBlue, fontSize = 11.sp,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
