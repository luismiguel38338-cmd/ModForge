package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ModProjectDao {
    @Query("SELECT * FROM mod_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<ModProjectEntity>>

    @Query("SELECT * FROM mod_projects WHERE id = :id")
    fun observeProjectById(id: Long): Flow<ModProjectEntity?>

    @Query("SELECT * FROM mod_projects WHERE id = :id")
    suspend fun getProjectById(id: Long): ModProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: ModProjectEntity): Long

    @Update
    suspend fun updateProject(project: ModProjectEntity)

    @Query("DELETE FROM mod_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Long)
}

@Dao
interface ModPatchDao {
    @Query("SELECT * FROM mod_patches WHERE projectId = :projectId ORDER BY createdAt DESC")
    fun observePatchesForProject(projectId: Long): Flow<List<ModPatchEntity>>

    @Query("SELECT * FROM mod_patches")
    fun observeAllPatches(): Flow<List<ModPatchEntity>>

    @Query("SELECT * FROM mod_patches WHERE projectId = :projectId ORDER BY createdAt ASC")
    suspend fun getPatchesForProject(projectId: Long): List<ModPatchEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPatch(patch: ModPatchEntity): Long

    @Update
    suspend fun updatePatch(patch: ModPatchEntity)

    @Query("DELETE FROM mod_patches WHERE id = :id")
    suspend fun deletePatchById(id: Long)

    @Query("UPDATE mod_patches SET enabled = :enabled WHERE id = :id")
    suspend fun setPatchEnabled(id: Long, enabled: Boolean)
}

@Dao
interface BuildRecordDao {
    @Query("SELECT * FROM build_records WHERE projectId = :projectId ORDER BY builtAt DESC")
    fun observeBuildsForProject(projectId: Long): Flow<List<BuildRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBuild(record: BuildRecordEntity): Long
}
