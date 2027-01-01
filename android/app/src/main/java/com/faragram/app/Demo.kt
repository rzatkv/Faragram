package com.faragram.app

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/** Fully offline demo: local mock data only, no server, clearly labeled Demo. */
object Demo {
    var enabled = false
    private var nextId = 1000
    private val messages = mutableMapOf<Int, JSONArray>()
    private val replies = listOf(
        "Nice! This is a simulated Demo reply.",
        "Got it. In Demo mode everything stays on this phone.",
        "Try **bold**, `mono` and ||spoiler|| formatting!",
        "Secret chats, snow and Premium are all free here."
    )
    private var replyIndex = 0

    private fun msg(id: Int, sender: Int, name: String, body: String, time: String) = JSONObject()
        .put("id", id).put("sender_id", sender).put("sender_name", name)
        .put("body", body).put("created_at", "2027-01-01T$time:00").put("encrypted", false)

    private fun seed(chatId: Int): JSONArray {
        messages[chatId]?.let { return it }
        val arr = JSONArray()
        when (chatId) {
            1 -> {
                arr.put(msg(1, 2, "Farnaz", "Hi Reza! Welcome to Faragram Demo", "21:30"))
                arr.put(msg(2, 1, "Reza", "Hi! It looks like Telegram", "21:31"))
                arr.put(msg(3, 2, "Farnaz", "Send me a message, I will reply automatically", "21:32"))
            }
            2 -> arr.put(msg(4, 3, "Ali", "Secret chat demo, self-destruct timer works here", "21:20"))
            3 -> {
                arr.put(msg(5, 4, "Sara", "Friends group is ready", "20:15"))
                arr.put(msg(6, 5, "Mina", "Premium features are free locally", "20:16"))
            }
            else -> arr.put(msg(7, 6, "Support", "Demo mode: no server needed", "19:00"))
        }
        messages[chatId] = arr
        return arr
    }

    private fun chat(id: Int, kind: String, title: String, last: String, unread: Int,
                     peerId: Int, online: Boolean) = JSONObject()
        .put("id", id).put("kind", kind).put("title", title).put("unread", unread)
        .put("last_message", JSONObject().put("body", last)
            .put("created_at", "2027-01-01T21:32:00").put("encrypted", false))
        .put("members", JSONArray().put(JSONObject().put("id", peerId)
            .put("is_online", online).put("public_key", JSONObject.NULL)))

    suspend fun call(method: String, path: String, body: JSONObject?): String {
        val clean = path.substringBefore("?")
        return when {
            clean == "/chats" && method == "GET" -> JSONArray()
                .put(chat(1, "direct", "Farnaz (Demo)", "Send me a message", 2, 2, true))
                .put(chat(2, "secret", "Ali (Secret Demo)", "Self-destruct timer works", 0, 3, false))
                .put(chat(3, "group", "Friends (Demo)", "Premium is free locally", 1, 4, true))
                .put(chat(4, "direct", "Faragram Support (Demo)", "No server needed", 0, 6, true))
                .toString()
            clean == "/contacts" && method == "GET" -> JSONArray()
                .put(contact(1, 2, "Farnaz", "+98 912 000 0001"))
                .put(contact(2, 3, "Ali", "+98 912 000 0002"))
                .put(contact(3, 4, "Sara", "+98 912 000 0003"))
                .put(contact(4, 5, "Mina", "+98 912 000 0004"))
                .toString()
            clean == "/contacts" -> "{}"
            clean == "/chats/direct" -> {
                val uid = body?.optInt("user_id") ?: 2
                val secret = body?.optBoolean("secret") ?: false
                val id = if (secret) 2 else uid - 1
                JSONObject().put("id", id).put("kind", if (secret) "secret" else "direct")
                    .put("title", listOf("Farnaz (Demo)", "Ali (Demo)", "Sara (Demo)", "Mina (Demo)")
                        .getOrElse(uid - 2) { "Demo" })
                    .put("members", JSONArray()).toString()
            }
            clean == "/chats/group" -> JSONObject().put("id", 3).put("kind", "group")
                .put("title", body?.optString("title") ?: "Friends (Demo)").toString()
            clean.matches(Regex("/chats/\\d+/messages")) && method == "GET" ->
                seed(clean.split("/")[2].toInt()).toString()
            clean.matches(Regex("/chats/\\d+/messages")) -> {
                val chatId = clean.split("/")[2].toInt()
                val arr = seed(chatId)
                arr.put(msg(nextId++, 1, "Reza", body?.optString("body") ?: "", "21:35"))
                delay(900)
                arr.put(msg(nextId++, 2, "Demo", replies[replyIndex++ % replies.size], "21:35"))
                "{}"
            }
            else -> "{}"
        }
    }

    private fun contact(id: Int, uid: Int, name: String, phone: String) = JSONObject()
        .put("id", id).put("phone", phone).put("name", name)
        .put("user", JSONObject().put("id", uid).put("phone", phone)
            .put("name", name).put("username", JSONObject.NULL))
}
