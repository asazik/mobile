package ru.fusion.camera.diagnostics

import org.json.JSONArray
import org.json.JSONObject

enum class SupportStatus(val label: String) {
    SUPPORTED("Поддерживается"),
    NOT_SUPPORTED("Не поддерживается"),
    UNKNOWN("Не удалось определить"),
}

data class CheckResult(
    val name: String,
    val status: SupportStatus,
    val details: String,
)

data class DiagnosticError(
    val time: String,
    val component: String,
    val message: String,
)

data class StreamSizes(
    val name: String,
    val status: SupportStatus,
    val sizes: List<String>,
)

data class CameraReport(
    val id: String,
    val facing: String,
    val hardwareLevel: String,
    val physicalIds: List<String>,
    val focalLengths: List<String>,
    val apertures: List<String>,
    val sensorPhysicalSize: String,
    val pixelArray: String,
    val activeArray: String,
    val orientation: String,
    val flash: String,
    val capabilities: List<String>,
    val capabilitiesCheck: CheckResult,
    val streamSizes: List<StreamSizes>,
    val aeFpsRanges: CheckResult,
    val highSpeedVideo: CheckResult,
    val highSpeedDetails: List<String>,
    val opticalStabilization: CheckResult,
    val videoStabilization: CheckResult,
    val fourK30: CheckResult,
    val fourK60: CheckResult,
)

data class EncoderReport(
    val name: String,
    val mimeType: String,
    val hardwareAccelerated: Boolean?,
    val softwareOnly: Boolean?,
    val widthRange: String,
    val heightRange: String,
    val frameRateRange: String,
    val profiles: List<String>,
    val fourK30: CheckResult,
    val fourK60: CheckResult,
)

data class ConcurrentCameraReport(
    val check: CheckResult,
    val groups: List<List<String>>,
)

data class DeviceReport(
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val product: String,
    val androidRelease: String,
    val apiLevel: Int,
    val buildDisplay: String,
    val buildId: String,
    val fingerprint: String,
)

data class DiagnosticReport(
    val generatedAt: String,
    val device: DeviceReport,
    val cameraListCheck: CheckResult,
    val cameras: List<CameraReport>,
    val concurrentCameras: ConcurrentCameraReport,
    val encoderListCheck: CheckResult,
    val encoders: List<EncoderReport>,
    val fourK30: CheckResult,
    val fourK60: CheckResult,
    val errors: List<DiagnosticError>,
) {
    fun toJson(): String = JSONObject().apply {
        put("generatedAt", generatedAt)
        put("device", device.toJson())
        put("cameraListCheck", cameraListCheck.toJson())
        put("cameras", JSONArray().apply { cameras.forEach { put(it.toJson()) } })
        put(
            "concurrentCameras",
            JSONObject().apply {
                put("check", concurrentCameras.check.toJson())
                put(
                    "groups",
                    JSONArray().apply {
                        concurrentCameras.groups.forEach { group ->
                            put(JSONArray().apply { group.forEach { put(it) } })
                        }
                    },
                )
            },
        )
        put("encoderListCheck", encoderListCheck.toJson())
        put("encoders", JSONArray().apply { encoders.forEach { put(it.toJson()) } })
        put("fourK30", fourK30.toJson())
        put("fourK60", fourK60.toJson())
        put("errors", JSONArray().apply { errors.forEach { put(it.toJson()) } })
    }.toString(2)
}

private fun CheckResult.toJson() = JSONObject().apply {
    put("name", name)
    put("status", status.label)
    put("details", details)
}

private fun DiagnosticError.toJson() = JSONObject().apply {
    put("time", time)
    put("component", component)
    put("message", message)
}

private fun StreamSizes.toJson() = JSONObject().apply {
    put("name", name)
    put("status", status.label)
    put("sizes", JSONArray().apply { this@toJson.sizes.forEach { put(it) } })
}

private fun CameraReport.toJson() = JSONObject().apply {
    put("id", id)
    put("facing", facing)
    put("hardwareLevel", hardwareLevel)
    put("physicalIds", JSONArray().apply { physicalIds.forEach { put(it) } })
    put("focalLengths", JSONArray().apply { focalLengths.forEach { put(it) } })
    put("apertures", JSONArray().apply { apertures.forEach { put(it) } })
    put("sensorPhysicalSize", sensorPhysicalSize)
    put("pixelArray", pixelArray)
    put("activeArray", activeArray)
    put("orientation", orientation)
    put("flash", flash)
    put("capabilities", JSONArray().apply { capabilities.forEach { put(it) } })
    put("capabilitiesCheck", capabilitiesCheck.toJson())
    put("streamSizes", JSONArray().apply { streamSizes.forEach { put(it.toJson()) } })
    put("aeFpsRanges", aeFpsRanges.toJson())
    put("highSpeedVideo", highSpeedVideo.toJson())
    put("highSpeedDetails", JSONArray().apply { highSpeedDetails.forEach { put(it) } })
    put("opticalStabilization", opticalStabilization.toJson())
    put("videoStabilization", videoStabilization.toJson())
    put("fourK30", fourK30.toJson())
    put("fourK60", fourK60.toJson())
}

private fun EncoderReport.toJson() = JSONObject().apply {
    put("name", name)
    put("mimeType", mimeType)
    put("hardwareAccelerated", hardwareAccelerated)
    put("softwareOnly", softwareOnly)
    put("widthRange", widthRange)
    put("heightRange", heightRange)
    put("frameRateRange", frameRateRange)
    put("profiles", JSONArray().apply { profiles.forEach { put(it) } })
    put("fourK30", fourK30.toJson())
    put("fourK60", fourK60.toJson())
}

private fun DeviceReport.toJson() = JSONObject().apply {
    put("manufacturer", manufacturer)
    put("brand", brand)
    put("model", model)
    put("device", device)
    put("product", product)
    put("androidRelease", androidRelease)
    put("apiLevel", apiLevel)
    put("buildDisplay", buildDisplay)
    put("buildId", buildId)
    put("fingerprint", fingerprint)
}
