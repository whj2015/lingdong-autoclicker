package com.example.data.firebase

import com.example.data.model.ClickMode
import com.example.data.model.ClickPoint
import com.example.data.model.ClickPreset
import com.example.data.model.PresetBounds
import com.example.data.model.StopMode
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

sealed interface PresetImportResult {
    data class Success(val presets: List<ClickPreset>, val warnings: List<String>) : PresetImportResult
    data class Failure(val code: String, val message: String, val suggestion: String) : PresetImportResult
}

object PresetJsonCodec {
    private const val SCHEMA_VERSION = 1

    fun exportPresets(presets: List<ClickPreset>): String {
        val root = JSONObject().apply {
            put("app", "LingdongClicker")
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAtMs", System.currentTimeMillis())
            put("presets", JSONArray().apply {
                presets.forEach { preset ->
                    put(presetToJson(preset))
                }
            })
        }
        return root.toString(2)
    }

    fun exportSinglePreset(preset: ClickPreset): String = exportPresets(listOf(preset))

    private fun presetToJson(preset: ClickPreset): JSONObject = JSONObject().apply {
        put("name", preset.name)
        put("description", preset.description)
        put("mode", preset.clickModeEnum.name)
        put("intervalMs", preset.intervalMs)
        put("pressDurationMs", preset.pressDurationMs)
        put("randomOffsetPx", preset.randomOffsetPx)
        put("randomIntervalJitterMs", preset.randomIntervalJitterMs)
        put("stopMode", preset.stopModeEnum.name)
        put("stopDurationSec", preset.stopDurationSec)
        put("stopCount", preset.stopCount)
        put("antiDetectEnabled", preset.antiDetectEnabled)
        put("favorite", preset.favorite)
        put("points", JSONArray().apply {
            preset.points.forEach { pt ->
                put(JSONObject().apply {
                    put("xRatio", pt.xRatio)
                    put("yRatio", pt.yRatio)
                    put("delayMs", pt.delayMs)
                    put("label", pt.label)
                })
            }
        })
    }

    fun importPresets(rawJson: String, targetUserId: String): PresetImportResult {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return PresetImportResult.Failure(
                code = "ERR_IMPORT_EMPTY",
                message = "导入内容为空，未检测到配置数据。",
                suggestion = "请选择有效的 .json 配置文件，或粘贴从灵动连点导出的配置文本。"
            )
        }

        return try {
            val root = JSONObject(trimmed)
            val presetsArray: JSONArray = when {
                root.has("presets") -> root.getJSONArray("presets")
                root.has("name") && root.has("intervalMs") -> JSONArray().put(root)
                else -> return PresetImportResult.Failure(
                    code = "ERR_SCHEMA_MISSING",
                    message = "JSON 中缺少 presets 数组或核心字段 (name / intervalMs)。",
                    suggestion = "请确认文件由灵动连点导出，格式包含 presets 字段。"
                )
            }

            if (presetsArray.length() == 0) {
                return PresetImportResult.Failure(
                    code = "ERR_EMPTY_PRESETS",
                    message = "配置文件中的 presets 列表为空。",
                    suggestion = "请先在源设备保存至少一个点击方案后再导出。"
                )
            }

            val parsed = mutableListOf<ClickPreset>()
            val warnings = mutableListOf<String>()

            for (i in 0 until presetsArray.length().coerceAtMost(50)) {
                val obj = presetsArray.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) {
                    warnings.add("第 ${i + 1} 条配置缺少名称，已自动命名为「导入方案 ${i + 1}」")
                }

                val rawInterval = obj.optLong("intervalMs", 100L)
                if (rawInterval < PresetBounds.MIN_INTERVAL_MS || rawInterval > PresetBounds.MAX_INTERVAL_MS) {
                    warnings.add("方案「${name.ifEmpty { "#${i + 1}" }}」的间隔 ${rawInterval}ms 超出安全范围，已自动修正。")
                }

                val pointsArray = obj.optJSONArray("points")
                val points = mutableListOf<ClickPoint>()
                if (pointsArray != null) {
                    for (pIdx in 0 until pointsArray.length().coerceAtMost(PresetBounds.MAX_POINTS)) {
                        val ptObj = pointsArray.optJSONObject(pIdx) ?: continue
                        points.add(
                            ClickPoint(
                                xRatio = ptObj.optDouble("xRatio", 0.5).coerceIn(0.05, 0.95),
                                yRatio = ptObj.optDouble("yRatio", 0.5).coerceIn(0.05, 0.95),
                                delayMs = ptObj.optLong("delayMs", 0L).coerceIn(0L, PresetBounds.MAX_INTERVAL_MS),
                                label = ptObj.optString("label", "点位 ${pIdx + 1}").ifBlank { "点位 ${pIdx + 1}" }.take(24)
                            )
                        )
                    }
                }
                if (points.isEmpty()) {
                    points.add(ClickPoint(0.5, 0.5, 0L, "点位 1"))
                }

                val preset = ClickPreset(
                    userId = targetUserId,
                    name = name.ifEmpty { "导入方案 ${i + 1}" }.take(PresetBounds.MAX_NAME_LEN),
                    description = obj.optString("description", "").take(PresetBounds.MAX_DESC_LEN),
                    mode = ClickMode.fromRaw(obj.optString("mode", "SINGLE")).name,
                    intervalMs = rawInterval.coerceIn(PresetBounds.MIN_INTERVAL_MS, PresetBounds.MAX_INTERVAL_MS),
                    pressDurationMs = obj.optLong("pressDurationMs", 35L)
                        .coerceIn(PresetBounds.MIN_PRESS_MS, PresetBounds.MAX_PRESS_MS),
                    randomOffsetPx = obj.optLong("randomOffsetPx", 12L)
                        .coerceIn(PresetBounds.MIN_OFFSET_PX, PresetBounds.MAX_OFFSET_PX),
                    randomIntervalJitterMs = obj.optLong("randomIntervalJitterMs", 15L)
                        .coerceIn(PresetBounds.MIN_JITTER_MS, PresetBounds.MAX_JITTER_MS),
                    stopMode = StopMode.fromRaw(obj.optString("stopMode", "INFINITE")).name,
                    stopDurationSec = obj.optLong("stopDurationSec", 60L)
                        .coerceIn(PresetBounds.MIN_STOP_SEC, PresetBounds.MAX_STOP_SEC),
                    stopCount = obj.optLong("stopCount", 200L)
                        .coerceIn(PresetBounds.MIN_STOP_COUNT, PresetBounds.MAX_STOP_COUNT),
                    antiDetectEnabled = obj.optBoolean("antiDetectEnabled", true),
                    favorite = obj.optBoolean("favorite", false),
                    points = points
                )
                parsed.add(preset)
            }

            if (parsed.isEmpty()) {
                PresetImportResult.Failure(
                    code = "ERR_NO_VALID_ITEMS",
                    message = "未能解析出任何有效的点击方案条目。",
                    suggestion = "请检查 JSON 数据结构是否完整。"
                )
            } else {
                PresetImportResult.Success(parsed, warnings)
            }
        } catch (e: JSONException) {
            PresetImportResult.Failure(
                code = "ERR_JSON_SYNTAX",
                message = "JSON 语法格式解析错误：${e.localizedMessage ?: "括号或逗号不匹配"}",
                suggestion = "请确认复制的 JSON 文本完整无截断，或重新从源设备导出。"
            )
        } catch (e: Exception) {
            PresetImportResult.Failure(
                code = "ERR_IMPORT_UNKNOWN",
                message = "导入配置时发生异常：${e.localizedMessage ?: e.toString()}",
                suggestion = "请尝试重新选择文件或在设置页查看诊断日志。"
            )
        }
    }
}
