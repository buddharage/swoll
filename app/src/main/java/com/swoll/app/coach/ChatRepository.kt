package com.swoll.app.coach

import com.swoll.app.data.db.ChatDao
import com.swoll.app.data.db.ChatMessageEntity

/** Persists one conversation's wire-format history. Chat never syncs. */
class RoomChatStore(private val dao: ChatDao, private val conversation: String) : ChatStore {
    /** Rows sort by createdAt, so keep it strictly increasing even within one millisecond. */
    private var lastStamp = 0L

    override suspend fun load() = dao.messages(conversation).map { HistoryItem(it.role, it.apiContentJson) to it.text }
    override suspend fun append(item: HistoryItem, displayText: String) {
        lastStamp = maxOf(System.currentTimeMillis(), lastStamp + 1)
        dao.upsert(ChatMessageEntity(conversation = conversation, role = item.role, text = displayText, apiContentJson = item.json, createdAt = lastStamp))
    }
    override suspend fun clear() = dao.clear(conversation)
}
