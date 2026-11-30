package com.example.reallifetag.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.reallifetag.model.LobbyData
import com.example.reallifetag.model.PlayerNetworkState
import com.example.reallifetag.model.Role
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import kotlin.coroutines.resume

class IosLobbyRepository : LobbyRepository {
    private val baseUrl = "https://firestore.googleapis.com/v1/projects/real-life-tag/databases/(default)/documents/lobbies"

    override suspend fun createLobby(lobby: LobbyData): Result<Unit> = runCatching {
        val lobbyData = mapOf(
            "lobbyId" to lobby.lobbyId,
            "hostName" to lobby.hostName,
            "lobbyName" to lobby.lobbyName,
            "matchDuration" to lobby.matchDuration,
            "zoneSize" to lobby.zoneSize,
            "isZoneShrinkEnabled" to lobby.isZoneShrinkEnabled,
            "matchCenterLat" to lobby.matchCenterLat,
            "matchCenterLng" to lobby.matchCenterLng,
            "isMatchStarted" to lobby.isMatchStarted,
            "isHeadStartSkipped" to lobby.isHeadStartSkipped,
            "headStartMinutes" to lobby.headStartMinutes,
            "pingIntervalMinutes" to lobby.pingIntervalMinutes,
            "players" to lobby.players.map { p ->
                val pMap = mutableMapOf<String, Any?>(
                    "id" to p.deviceId,
                    "name" to p.nickname,
                    "role" to p.role.name,
                    "lat" to p.latitude,
                    "lng" to p.longitude,
                    "isTagged" to p.isTagged
                )
                if (p.lastPingLat != null) pMap["lastPingLat"] = p.lastPingLat
                if (p.lastPingLng != null) pMap["lastPingLng"] = p.lastPingLng
                pMap
            },
            "updatedAt" to currentTimeMillis()
        )
        val body = mapOf("fields" to lobbyData.mapValues { toFirestoreField(it.value) })
        val json = toJson(body)
        val success = httpPatch("$baseUrl/${lobby.lobbyId}", json)
        if (!success) error("Failed to create lobby in Firestore")
    }

    override suspend fun getLobby(lobbyId: String): Result<LobbyData?> = runCatching {
        fetchLobby(lobbyId)
    }

    override suspend fun joinLobby(lobbyId: String, player: PlayerNetworkState): Result<Unit> = runCatching {
        val currentLobby = fetchLobby(lobbyId) ?: error("Lobby not found")
        val updatedPlayers = currentLobby.players.filter { it.deviceId != player.deviceId }.toMutableList()
        updatedPlayers.add(player)

        val playersData = updatedPlayers.map { p ->
            val pMap = mutableMapOf<String, Any?>(
                "id" to p.deviceId,
                "name" to p.nickname,
                "role" to p.role.name,
                "lat" to p.latitude,
                "lng" to p.longitude,
                "isTagged" to p.isTagged
            )
            if (p.lastPingLat != null) pMap["lastPingLat"] = p.lastPingLat
            if (p.lastPingLng != null) pMap["lastPingLng"] = p.lastPingLng
            pMap
        }
        val body = mapOf(
            "fields" to mapOf(
                "players" to toFirestoreField(playersData),
                "updatedAt" to toFirestoreField(currentTimeMillis())
            )
        )
        val url = "$baseUrl/$lobbyId?updateMask.fieldPaths=players&updateMask.fieldPaths=updatedAt"
        val success = httpPatch(url, toJson(body))
        if (!success) error("Failed to join lobby")
    }

    override suspend fun leaveLobby(lobbyId: String, playerId: String, isHost: Boolean): Result<Unit> = runCatching {
        if (isHost) {
            httpDelete("$baseUrl/$lobbyId")
        } else {
            val currentLobby = fetchLobby(lobbyId) ?: return@runCatching
            val updatedPlayers = currentLobby.players.filter { it.deviceId != playerId }
            val playersData = updatedPlayers.map { p ->
                val pMap = mutableMapOf<String, Any?>(
                    "id" to p.deviceId,
                    "name" to p.nickname,
                    "role" to p.role.name,
                    "lat" to p.latitude,
                    "lng" to p.longitude,
                    "isTagged" to p.isTagged
                )
                if (p.lastPingLat != null) pMap["lastPingLat"] = p.lastPingLat
                if (p.lastPingLng != null) pMap["lastPingLng"] = p.lastPingLng
                pMap
            }
            val body = mapOf(
                "fields" to mapOf(
                    "players" to toFirestoreField(playersData),
                    "updatedAt" to toFirestoreField(currentTimeMillis())
                )
            )
            val url = "$baseUrl/$lobbyId?updateMask.fieldPaths=players&updateMask.fieldPaths=updatedAt"
            httpPatch(url, toJson(body))
        }
    }

    override fun observeLobbies(): Flow<List<LobbyData>> = flow {
        while (currentCoroutineContext().isActive) {
            val list = fetchAllLobbies()
            emit(list)
            delay(2000L)
        }
    }

    override fun observeLobby(lobbyId: String): Flow<LobbyData?> = flow {
        while (currentCoroutineContext().isActive) {
            val lobby = fetchLobby(lobbyId)
            emit(lobby)
            delay(1500L)
        }
    }

    override suspend fun updatePlayerLocation(
        lobbyId: String,
        playerId: String,
        lat: Double,
        lng: Double,
        isTagged: Boolean,
        lastPingLat: Double?,
        lastPingLng: Double?
    ): Result<Unit> = runCatching {
        val currentLobby = fetchLobby(lobbyId) ?: return@runCatching
        val updatedPlayers = currentLobby.players.map { p ->
            if (p.deviceId == playerId) {
                p.copy(
                    latitude = lat,
                    longitude = lng,
                    isTagged = isTagged,
                    lastPingLat = lastPingLat ?: p.lastPingLat,
                    lastPingLng = lastPingLng ?: p.lastPingLng
                )
            } else {
                p
            }
        }
        val playersData = updatedPlayers.map { p ->
            val pMap = mutableMapOf<String, Any?>(
                "id" to p.deviceId,
                "name" to p.nickname,
                "role" to p.role.name,
                "lat" to p.latitude,
                "lng" to p.longitude,
                "isTagged" to p.isTagged
            )
            if (p.lastPingLat != null) pMap["lastPingLat"] = p.lastPingLat
            if (p.lastPingLng != null) pMap["lastPingLng"] = p.lastPingLng
            pMap
        }
        val body = mapOf(
            "fields" to mapOf(
                "players" to toFirestoreField(playersData),
                "updatedAt" to toFirestoreField(currentTimeMillis())
            )
        )
        val url = "$baseUrl/$lobbyId?updateMask.fieldPaths=players&updateMask.fieldPaths=updatedAt"
        httpPatch(url, toJson(body))
    }

    override suspend fun startMatch(lobbyId: String, players: List<PlayerNetworkState>): Result<Unit> = runCatching {
        val playersData = players.map { p ->
            val pMap = mutableMapOf<String, Any?>(
                "id" to p.deviceId,
                "name" to p.nickname,
                "role" to p.role.name,
                "lat" to p.latitude,
                "lng" to p.longitude,
                "isTagged" to p.isTagged
            )
            if (p.lastPingLat != null) pMap["lastPingLat"] = p.lastPingLat
            if (p.lastPingLng != null) pMap["lastPingLng"] = p.lastPingLng
            pMap
        }
        val body = mapOf(
            "fields" to mapOf(
                "isMatchStarted" to toFirestoreField(true),
                "players" to toFirestoreField(playersData),
                "updatedAt" to toFirestoreField(currentTimeMillis())
            )
        )
        val url = "$baseUrl/$lobbyId?updateMask.fieldPaths=isMatchStarted&updateMask.fieldPaths=players&updateMask.fieldPaths=updatedAt"
        httpPatch(url, toJson(body))
    }

    override suspend fun skipHeadStart(lobbyId: String): Result<Unit> = runCatching {
        val body = mapOf(
            "fields" to mapOf(
                "isHeadStartSkipped" to toFirestoreField(true),
                "updatedAt" to toFirestoreField(currentTimeMillis())
            )
        )
        val url = "$baseUrl/$lobbyId?updateMask.fieldPaths=isHeadStartSkipped&updateMask.fieldPaths=updatedAt"
        httpPatch(url, toJson(body))
    }

    private suspend fun fetchLobby(lobbyId: String): LobbyData? {
        val jsonStr = httpGet("$baseUrl/$lobbyId") ?: return null
        val docMap = parseJson(jsonStr) ?: return null
        val fields = docMap["fields"] as? Map<*, *> ?: return null
        val plainMap = extractFirestoreFields(fields)
        return parseLobby(lobbyId, plainMap)
    }

    private suspend fun fetchAllLobbies(): List<LobbyData> {
        val jsonStr = httpGet(baseUrl) ?: return emptyList()
        val rootMap = parseJson(jsonStr) ?: return emptyList()
        val docs = rootMap["documents"] as? List<*> ?: emptyList<Any>()
        val now = currentTimeMillis()

        return docs.mapNotNull { item ->
            val doc = item as? Map<*, *> ?: return@mapNotNull null
            val name = doc["name"]?.toString() ?: ""
            val docId = name.substringAfterLast("/")
            val fields = doc["fields"] as? Map<*, *> ?: return@mapNotNull null
            val plainMap = extractFirestoreFields(fields)

            val isMatchStarted = plainMap["isMatchStarted"] as? Boolean ?: false
            val rawPlayers = plainMap["players"] as? List<*> ?: emptyList<Any>()
            val hostName = plainMap["hostName"] as? String ?: ""
            val updatedAt = (plainMap["updatedAt"] as? Number)?.toLong() ?: 0L

            val hasHost = rawPlayers.any { pObj ->
                val pMap = pObj as? Map<*, *> ?: return@any false
                val pName = pMap["name"] as? String ?: ""
                pName.contains("(Host)") || (hostName.isNotBlank() && pName.startsWith(hostName))
            }
            val isStale = (updatedAt > 0L && (now - updatedAt) > 30 * 60 * 1000L)

            if (isMatchStarted || rawPlayers.isEmpty() || !hasHost || isStale) {
                return@mapNotNull null
            }
            parseLobby(docId, plainMap)
        }
    }

    private fun parseLobby(docId: String, data: Map<String, Any?>): LobbyData {
        val rawPlayers = data["players"] as? List<*> ?: emptyList<Any>()
        val parsedPlayers = rawPlayers.mapNotNull { item ->
            val pMap = item as? Map<*, *> ?: return@mapNotNull null
            val id = pMap["id"]?.toString() ?: return@mapNotNull null
            val name = pMap["name"]?.toString() ?: "Player"
            val roleStr = pMap["role"]?.toString() ?: Role.RUNNER.name
            val role = try { Role.valueOf(roleStr) } catch (e: Exception) { Role.RUNNER }
            val lat = (pMap["lat"] as? Number)?.toDouble() ?: 0.0
            val lng = (pMap["lng"] as? Number)?.toDouble() ?: 0.0
            val isTagged = (pMap["isTagged"] as? Boolean) ?: false
            val lastPingLat = (pMap["lastPingLat"] as? Number)?.toDouble()
            val lastPingLng = (pMap["lastPingLng"] as? Number)?.toDouble()
            PlayerNetworkState(
                deviceId = id,
                nickname = name,
                role = role,
                latitude = lat,
                longitude = lng,
                isTagged = isTagged,
                lastPingLat = lastPingLat,
                lastPingLng = lastPingLng,
                isHost = name.contains("(Host)")
            )
        }

        return LobbyData(
            lobbyId = (data["lobbyId"] as? String) ?: docId,
            hostName = (data["hostName"] as? String) ?: "Host",
            lobbyName = (data["lobbyName"] as? String) ?: "Match Lobby",
            matchDuration = (data["matchDuration"] as? Number)?.toInt() ?: 30,
            zoneSize = (data["zoneSize"] as? Number)?.toInt() ?: 350,
            isZoneShrinkEnabled = (data["isZoneShrinkEnabled"] as? Boolean) ?: true,
            matchCenterLat = (data["matchCenterLat"] as? Number)?.toDouble() ?: 37.7749,
            matchCenterLng = (data["matchCenterLng"] as? Number)?.toDouble() ?: -122.4194,
            isMatchStarted = (data["isMatchStarted"] as? Boolean) ?: false,
            isHeadStartSkipped = (data["isHeadStartSkipped"] as? Boolean) ?: false,
            headStartMinutes = (data["headStartMinutes"] as? Number)?.toInt() ?: 3,
            pingIntervalMinutes = (data["pingIntervalMinutes"] as? Number)?.toInt() ?: 2,
            players = parsedPlayers,
            updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun currentTimeMillis(): Long {
        return (NSDate().timeIntervalSince1970 * 1000.0).toLong()
    }

    private suspend fun httpGet(urlStr: String): String? = suspendCancellableCoroutine { cont ->
        val url = NSURL.URLWithString(urlStr) ?: run {
            cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val request = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod("GET")
            setValue("application/json", forHTTPHeaderField = "Accept")
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { data, _, error ->
            if (error != null || data == null) {
                cont.resume(null)
            } else {
                val str = NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
                cont.resume(str)
            }
        }
        task.resume()
    }

    private suspend fun httpPatch(urlStr: String, jsonBody: String): Boolean = suspendCancellableCoroutine { cont ->
        val url = NSURL.URLWithString(urlStr) ?: run {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        val request = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod("PATCH")
            setValue("application/json", forHTTPHeaderField = "Content-Type")
            setValue("application/json", forHTTPHeaderField = "Accept")
            val nsData = (jsonBody as NSString).dataUsingEncoding(NSUTF8StringEncoding)
            setHTTPBody(nsData)
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { _, response, error ->
            val httpResp = response as? NSHTTPURLResponse
            val code = httpResp?.statusCode?.toInt() ?: 0
            cont.resume(error == null && code in 200..299)
        }
        task.resume()
    }

    private suspend fun httpDelete(urlStr: String): Boolean = suspendCancellableCoroutine { cont ->
        val url = NSURL.URLWithString(urlStr) ?: run {
            cont.resume(false)
            return@suspendCancellableCoroutine
        }
        val request = NSMutableURLRequest.requestWithURL(url).apply {
            setHTTPMethod("DELETE")
        }
        val task = NSURLSession.sharedSession.dataTaskWithRequest(request) { _, response, error ->
            val httpResp = response as? NSHTTPURLResponse
            val code = httpResp?.statusCode?.toInt() ?: 0
            cont.resume(error == null && code in 200..299)
        }
        task.resume()
    }

    private fun extractFirestoreFields(fieldsMap: Map<*, *>?): Map<String, Any?> {
        if (fieldsMap == null) return emptyMap()
        val result = mutableMapOf<String, Any?>()
        fieldsMap.forEach { (k, v) ->
            val key = k?.toString() ?: return@forEach
            val valMap = v as? Map<*, *> ?: return@forEach
            val parsedVal = extractFirestoreValue(valMap)
            result[key] = parsedVal
        }
        return result
    }

    private fun extractFirestoreValue(valMap: Map<*, *>): Any? {
        valMap["stringValue"]?.let { return it.toString() }
        valMap["booleanValue"]?.let {
            return (it as? Boolean) ?: (it.toString() == "true" || it.toString() == "1")
        }
        valMap["doubleValue"]?.let {
            return (it as? Number)?.toDouble() ?: it.toString().toDoubleOrNull() ?: 0.0
        }
        valMap["integerValue"]?.let {
            return (it as? Number)?.toLong() ?: it.toString().toLongOrNull() ?: 0L
        }
        (valMap["arrayValue"] as? Map<*, *>)?.let { arrMap ->
            val rawValues = arrMap["values"] as? List<*> ?: emptyList<Any>()
            return rawValues.mapNotNull {
                val itemMap = it as? Map<*, *> ?: return@mapNotNull null
                extractFirestoreValue(itemMap)
            }
        }
        (valMap["mapValue"] as? Map<*, *>)?.let { mapVal ->
            val fields = mapVal["fields"] as? Map<*, *> ?: emptyMap<Any, Any>()
            return extractFirestoreFields(fields)
        }
        return null
    }

    private fun toFirestoreField(value: Any?): Map<String, Any?> {
        return when (value) {
            null -> mapOf("nullValue" to null)
            is Boolean -> mapOf("booleanValue" to value)
            is Double, is Float -> mapOf("doubleValue" to value)
            is Int, is Long, is Short, is Byte -> mapOf("integerValue" to value.toString())
            is String -> mapOf("stringValue" to value)
            is List<*> -> mapOf("arrayValue" to mapOf("values" to value.map { toFirestoreField(it) }))
            is Map<*, *> -> mapOf("mapValue" to mapOf("fields" to value.entries.associate { (k, v) ->
                k.toString() to toFirestoreField(v)
            }))
            else -> mapOf("stringValue" to value.toString())
        }
    }

    private fun toJson(value: Any?): String {
        return when (value) {
            null -> "null"
            is Boolean -> value.toString()
            is Number -> value.toString()
            is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
            is List<*> -> value.joinToString(prefix = "[", postfix = "]", separator = ",") { toJson(it) }
            is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}", separator = ",") {
                "\"${it.key}\":${toJson(it.value)}"
            }
            else -> "\"" + value.toString().replace("\"", "\\\"") + "\""
        }
    }
}

class SimpleJsonParser(private val src: String) {
    private var i = 0

    fun parse(): Any? {
        skipWhitespace()
        if (i >= src.length) return null
        return parseValue()
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        if (i >= src.length) return null
        return when (src[i]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            else -> parseNumber()
        }
    }

    private fun parseObject(): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        i++ // skip '{'
        skipWhitespace()
        if (i < src.length && src[i] == '}') {
            i++
            return map
        }
        while (i < src.length) {
            skipWhitespace()
            val key = parseString()
            skipWhitespace()
            if (i < src.length && src[i] == ':') i++ // skip ':'
            val value = parseValue()
            map[key] = value
            skipWhitespace()
            if (i < src.length && src[i] == ',') {
                i++
            } else if (i < src.length && src[i] == '}') {
                i++
                break
            }
        }
        return map
    }

    private fun parseArray(): List<Any?> {
        val list = mutableListOf<Any?>()
        i++ // skip '['
        skipWhitespace()
        if (i < src.length && src[i] == ']') {
            i++
            return list
        }
        while (i < src.length) {
            val value = parseValue()
            list.add(value)
            skipWhitespace()
            if (i < src.length && src[i] == ',') {
                i++
            } else if (i < src.length && src[i] == ']') {
                i++
                break
            }
        }
        return list
    }

    private fun parseString(): String {
        i++ // skip opening '"'
        val sb = StringBuilder()
        while (i < src.length) {
            val c = src[i++]
            if (c == '"') break
            if (c == '\\' && i < src.length) {
                when (val esc = src[i++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun parseBoolean(): Boolean {
        return if (src.startsWith("true", i)) {
            i += 4
            true
        } else {
            i += 5
            false
        }
    }

    private fun parseNull(): Any? {
        i += 4
        return null
    }

    private fun parseNumber(): Number {
        val start = i
        if (i < src.length && (src[i] == '-' || src[i] == '+')) i++
        while (i < src.length && (src[i].isDigit() || src[i] == '.' || src[i] == 'e' || src[i] == 'E' || src[i] == '-' || src[i] == '+')) {
            i++
        }
        val numStr = src.substring(start, i)
        return if (numStr.contains('.') || numStr.contains('e') || numStr.contains('E')) {
            numStr.toDoubleOrNull() ?: 0.0
        } else {
            numStr.toLongOrNull() ?: 0L
        }
    }

    private fun skipWhitespace() {
        while (i < src.length && (src[i] == ' ' || src[i] == '\t' || src[i] == '\n' || src[i] == '\r')) {
            i++
        }
    }
}

fun parseJson(jsonStr: String): Map<String, Any?>? {
    return try {
        SimpleJsonParser(jsonStr.trim()).parse() as? Map<String, Any?>
    } catch (e: Exception) {
        null
    }
}

@Composable
actual fun rememberLobbyRepository(): LobbyRepository {
    return remember { IosLobbyRepository() }
}
