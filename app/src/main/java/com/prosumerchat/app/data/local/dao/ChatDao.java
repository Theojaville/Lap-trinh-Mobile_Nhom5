package com.prosumerchat.app.data.local.dao;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.prosumerchat.app.data.local.entity.ChatEntity;

import java.util.List;

@Dao
public interface ChatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull ChatEntity chat);

    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    ChatEntity getChatByIdSync(@NonNull String chatId);

    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    LiveData<ChatEntity> observeChatById(@NonNull String chatId);

    @Query("SELECT * FROM chats ORDER BY isPinned DESC, lastMessageTime DESC")
    LiveData<List<ChatEntity>> observeAllChats();

    @Query("UPDATE chats SET isSecureMode = :secureMode, updatedAt = :updatedAt WHERE chatId = :chatId")
    void updateSecureMode(@NonNull String chatId, boolean secureMode, long updatedAt);

    @Query("UPDATE chats SET isWorkTab = :isWorkTab, updatedAt = :updatedAt WHERE chatId = :chatId")
    void updateWorkTab(@NonNull String chatId, boolean isWorkTab, long updatedAt);

    @Query("UPDATE chats SET lastMessageContent = :content, lastMessageSenderName = :senderName, lastMessageTime = :time, updatedAt = :time WHERE chatId = :chatId")
    void updateLastMessage(@NonNull String chatId, String content, String senderName, long time);
}
