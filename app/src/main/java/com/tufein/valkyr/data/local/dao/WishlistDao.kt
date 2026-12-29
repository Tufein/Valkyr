package com.tufein.valkyr.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.tufein.valkyr.data.local.entity.WishlistEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WishlistDao {

    @Query("SELECT * FROM wishlist ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<WishlistEntity>>

    @Query("SELECT * FROM wishlist")
    suspend fun getAll(): List<WishlistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: WishlistEntity): Long

    /** Adds [entry] unless the same title (by search key) and console are already on the list. */
    @Transaction
    suspend fun insertIfAbsent(entry: WishlistEntity): Long? {
        if (getAll().any { it.key == entry.key && it.consoleId == entry.consoleId }) return null
        return upsert(entry)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<WishlistEntity>)

    @Query("DELETE FROM wishlist WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE wishlist SET notifiedAt = :at WHERE id = :id")
    suspend fun markNotified(id: Long, at: Long?)
}
