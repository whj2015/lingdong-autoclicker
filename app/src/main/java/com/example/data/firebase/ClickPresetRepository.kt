package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.model.ClickPoint
import com.example.data.model.ClickPreset
import com.example.data.model.PresetBounds
import com.example.data.model.StarterPresets
import com.example.data.model.UserPreferences
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ClickPresetRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("请先使用 Google 账号登录后再访问云端配置。")
    }

    fun observePresets(userId: String): Flow<List<ClickPreset>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "当前登录账号与查询用户不一致" }
        val path = "users/$uid/presets"
        emitAll(
            db.collection("users").document(uid).collection("presets")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ClickPreset::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<ClickPreset> { it.favorite }
                            .thenByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePreferences(userId: String): Flow<UserPreferences?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "当前登录账号与查询用户不一致" }
        val path = "users/$uid/preferences/default"
        emitAll(
            db.collection("users").document(uid)
                .collection("preferences").document("default")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserPreferences::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createPreset(preset: ClickPreset): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/presets"
        return try {
            val uid = requireUserId()
            val sanitized = sanitizePreset(preset, uid)
            PresetBounds.validate(sanitized)?.let { msg ->
                return Result.failure(IllegalArgumentException(msg))
            }
            val docRef = db.collection("users").document(uid).collection("presets").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to sanitized.name,
                "description" to sanitized.description,
                "mode" to sanitized.mode,
                "intervalMs" to sanitized.intervalMs,
                "pressDurationMs" to sanitized.pressDurationMs,
                "randomOffsetPx" to sanitized.randomOffsetPx,
                "randomIntervalJitterMs" to sanitized.randomIntervalJitterMs,
                "stopMode" to sanitized.stopMode,
                "stopDurationSec" to sanitized.stopDurationSec,
                "stopCount" to sanitized.stopCount,
                "antiDetectEnabled" to sanitized.antiDetectEnabled,
                "favorite" to sanitized.favorite,
                "points" to sanitized.points.map { it.toFirestoreMap() },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updatePreset(preset: ClickPreset): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/presets/${preset.id}"
        return try {
            val uid = requireUserId()
            require(preset.id.isNotBlank()) { "配置方案 ID 不能为空" }
            val sanitized = sanitizePreset(preset, uid)
            PresetBounds.validate(sanitized)?.let { msg ->
                return Result.failure(IllegalArgumentException(msg))
            }
            val docRef = db.collection("users").document(uid).collection("presets").document(preset.id)
            docPath = docRef.path
            val updates = mapOf(
                "name" to sanitized.name,
                "description" to sanitized.description,
                "mode" to sanitized.mode,
                "intervalMs" to sanitized.intervalMs,
                "pressDurationMs" to sanitized.pressDurationMs,
                "randomOffsetPx" to sanitized.randomOffsetPx,
                "randomIntervalJitterMs" to sanitized.randomIntervalJitterMs,
                "stopMode" to sanitized.stopMode,
                "stopDurationSec" to sanitized.stopDurationSec,
                "stopCount" to sanitized.stopCount,
                "antiDetectEnabled" to sanitized.antiDetectEnabled,
                "favorite" to sanitized.favorite,
                "points" to sanitized.points.map { it.toFirestoreMap() },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(presetId: String, favorite: Boolean): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/presets/$presetId"
        return try {
            val uid = requireUserId()
            require(presetId.isNotBlank()) { "配置方案 ID 不能为空" }
            val docRef = db.collection("users").document(uid).collection("presets").document(presetId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "favorite" to favorite,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePreset(presetId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/presets/$presetId"
        return try {
            val uid = requireUserId()
            require(presetId.isNotBlank()) { "配置方案 ID 不能为空" }
            val docRef = db.collection("users").document(uid).collection("presets").document(presetId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(prefs: UserPreferences): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/preferences/default"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid)
                .collection("preferences").document("default")
            docPath = docRef.path
            val snapshot = docRef.get().await()
            val opacity = prefs.floatingPanelOpacity.coerceIn(0.35, 1.0)
            if (snapshot.exists()) {
                docRef.update(
                    mapOf(
                        "themeMode" to prefs.themeModeEnum.name,
                        "hapticFeedback" to prefs.hapticFeedback,
                        "soundFeedback" to prefs.soundFeedback,
                        "onboardingCompleted" to prefs.onboardingCompleted,
                        "floatingPanelOpacity" to opacity,
                        "hideTargetsInStealth" to prefs.hideTargetsInStealth,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "themeMode" to prefs.themeModeEnum.name,
                        "hapticFeedback" to prefs.hapticFeedback,
                        "soundFeedback" to prefs.soundFeedback,
                        "onboardingCompleted" to prefs.onboardingCompleted,
                        "floatingPanelOpacity" to opacity,
                        "hideTargetsInStealth" to prefs.hideTargetsInStealth,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedStarterPresetsIfEmpty(): Result<Int> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}/presets"
        return try {
            val uid = requireUserId()
            val col = db.collection("users").document(uid).collection("presets")
            path = col.path
            val existing = col.limit(1).get().await()
            if (!existing.isEmpty) {
                return Result.success(0)
            }
            val starters = StarterPresets.starterBundle(uid)
            val batch = db.batch()
            starters.forEach { preset ->
                val ref = col.document()
                val sanitized = sanitizePreset(preset, uid)
                batch.set(
                    ref,
                    mapOf(
                        "userId" to uid,
                        "name" to sanitized.name,
                        "description" to sanitized.description,
                        "mode" to sanitized.mode,
                        "intervalMs" to sanitized.intervalMs,
                        "pressDurationMs" to sanitized.pressDurationMs,
                        "randomOffsetPx" to sanitized.randomOffsetPx,
                        "randomIntervalJitterMs" to sanitized.randomIntervalJitterMs,
                        "stopMode" to sanitized.stopMode,
                        "stopDurationSec" to sanitized.stopDurationSec,
                        "stopCount" to sanitized.stopCount,
                        "antiDetectEnabled" to sanitized.antiDetectEnabled,
                        "favorite" to sanitized.favorite,
                        "points" to sanitized.points.map { it.toFirestoreMap() },
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(starters.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun restoreAllDefaults(keepExistingPresets: Boolean = false): Result<Unit> {
        var path = "users/${auth.currentUser?.uid ?: "unauthenticated"}"
        return try {
            val uid = requireUserId()
            path = "users/$uid/presets"
            if (!keepExistingPresets) {
                val col = db.collection("users").document(uid).collection("presets")
                val docs = col.get().await()
                val deleteBatch = db.batch()
                docs.documents.forEach { deleteBatch.delete(it.reference) }
                deleteBatch.commit().await()

                val seedBatch = db.batch()
                StarterPresets.starterBundle(uid).forEach { preset ->
                    val ref = col.document()
                    val sanitized = sanitizePreset(preset, uid)
                    seedBatch.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "name" to sanitized.name,
                            "description" to sanitized.description,
                            "mode" to sanitized.mode,
                            "intervalMs" to sanitized.intervalMs,
                            "pressDurationMs" to sanitized.pressDurationMs,
                            "randomOffsetPx" to sanitized.randomOffsetPx,
                            "randomIntervalJitterMs" to sanitized.randomIntervalJitterMs,
                            "stopMode" to sanitized.stopMode,
                            "stopDurationSec" to sanitized.stopDurationSec,
                            "stopCount" to sanitized.stopCount,
                            "antiDetectEnabled" to sanitized.antiDetectEnabled,
                            "favorite" to sanitized.favorite,
                            "points" to sanitized.points.map { it.toFirestoreMap() },
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                seedBatch.commit().await()
            }
            val prefResult = savePreferences(
                StarterPresets.defaultPreferences(uid).copy(onboardingCompleted = true)
            )
            if (prefResult.isFailure) return prefResult
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun sanitizePreset(preset: ClickPreset, uid: String): ClickPreset {
        val safePoints = preset.points.ifEmpty {
            listOf(ClickPoint(0.5, 0.5, 0L, "点位 1"))
        }.take(PresetBounds.MAX_POINTS).mapIndexed { index, pt ->
            ClickPoint(
                xRatio = pt.xRatio.coerceIn(0.05, 0.95),
                yRatio = pt.yRatio.coerceIn(0.05, 0.95),
                delayMs = pt.delayMs.coerceIn(0L, PresetBounds.MAX_INTERVAL_MS),
                label = pt.label.trim().ifEmpty { "点位 ${index + 1}" }.take(24)
            )
        }
        return preset.copy(
            userId = uid,
            name = preset.name.trim().take(PresetBounds.MAX_NAME_LEN),
            description = preset.description.trim().take(PresetBounds.MAX_DESC_LEN),
            mode = preset.clickModeEnum.name,
            intervalMs = preset.intervalMs.coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS),
            pressDurationMs = preset.pressDurationMs.coerceIn(PresetBounds.MIN_PRESS_MS, PresetBounds.MAX_PRESS_MS),
            randomOffsetPx = preset.randomOffsetPx.coerceIn(PresetBounds.MIN_OFFSET_PX, PresetBounds.MAX_OFFSET_PX),
            randomIntervalJitterMs = preset.randomIntervalJitterMs.coerceIn(PresetBounds.MIN_JITTER_MS, PresetBounds.MAX_JITTER_MS),
            stopMode = preset.stopModeEnum.name,
            stopDurationSec = preset.stopDurationSec.coerceIn(PresetBounds.MIN_STOP_SEC, PresetBounds.MAX_STOP_SEC),
            stopCount = preset.stopCount.coerceIn(PresetBounds.MIN_STOP_COUNT, PresetBounds.MAX_STOP_COUNT),
            points = safePoints
        )
    }
}
