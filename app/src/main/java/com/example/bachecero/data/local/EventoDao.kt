package com.example.bachecero.data.local

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface EventoDao {

    @Query("SELECT * FROM bache_eventos WHERE bacheId = :bacheId ORDER BY creadoEn ASC, id ASC")
    fun observarPorBache(bacheId: String): Flow<List<BacheEventoEntity>>

    @Upsert
    suspend fun guardarTodos(eventos: List<BacheEventoEntity>)
}
