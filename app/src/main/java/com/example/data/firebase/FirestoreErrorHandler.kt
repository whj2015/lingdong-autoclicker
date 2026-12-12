package com.example.data.firebase

import android.util.Log
import com.example.data.model.DiagnosticEvent
import com.example.data.model.DiagnosticSeverity
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val auth = FirebaseAuth.getInstance()
    val currentUser = auth.currentUser

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun mapThrowableToDiagnostic(
    exception: Throwable,
    category: String,
    operationHint: String
): DiagnosticEvent {
    val firestoreException = generateSequence(exception) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()

    return when (firestoreException?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> DiagnosticEvent(
            id = UUID.randomUUID().toString(),
            code = "ERR_CLOUD_PERMISSION",
            severity = DiagnosticSeverity.ERROR,
            category = category,
            title = "云端权限校验未通过",
            detail = "$operationHint：${firestoreException.message ?: "权限不足或参数超出安全范围"}",
            suggestion = "请确认已使用 Google 账号登录，并检查点击间隔、名称长度等参数是否符合安全范围。"
        )
        FirebaseFirestoreException.Code.UNAVAILABLE -> DiagnosticEvent(
            id = UUID.randomUUID().toString(),
            code = "ERR_CLOUD_OFFLINE",
            severity = DiagnosticSeverity.WARNING,
            category = category,
            title = "云端连接暂时不可用",
            detail = "$operationHint：当前处于离线或网络波动状态。",
            suggestion = "已启用本地缓存，网络恢复后将自动完成云端同步。"
        )
        FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> DiagnosticEvent(
            id = UUID.randomUUID().toString(),
            code = "ERR_CLOUD_QUOTA",
            severity = DiagnosticSeverity.ERROR,
            category = category,
            title = "云端免费读写额度已达上限",
            detail = "$operationHint：今日 Firestore 免费配额已用尽。",
            suggestion = "配额将于次日自动重置；您可先使用 JSON 导出功能本地保存配置。"
        )
        else -> DiagnosticEvent(
            id = UUID.randomUUID().toString(),
            code = "ERR_SYNC_GENERAL",
            severity = DiagnosticSeverity.ERROR,
            category = category,
            title = "$operationHint 失败",
            detail = exception.localizedMessage ?: exception.toString(),
            suggestion = "请检查网络连接或点击重试；如持续失败请复制诊断日志排查。"
        )
    }
}
