package ru.fusion.camera.diagnostics

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import android.view.SurfaceHolder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CameraDiagnostics {
    private const val FOUR_K_WIDTH = 3840
    private const val FOUR_K_HEIGHT = 2160
    private const val FPS_30 = 30
    private const val FPS_60 = 60

    fun collect(context: Context): DiagnosticReport {
        val errors = mutableListOf<DiagnosticError>()
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

        val cameraIds = try {
            manager.cameraIdList.toList()
        } catch (exception: Exception) {
            errors.add(error("Camera2 / список камер", exception))
            null
        }

        val cameras = cameraIds.orEmpty().mapNotNull { id ->
            try {
                readCamera(manager, id, errors)
            } catch (exception: Exception) {
                errors.add(error("Camera2 / камера $id", exception))
                null
            }
        }

        val concurrent = readConcurrentCameraSets(manager, errors)
        val codecScan = readEncoders(errors)

        val fourK30 = combineModeCheck(
            name = "4K 30 FPS",
            cameraChecks = cameras.map { it.fourK30 },
            encoders = codecScan.encoders,
            cameraListKnown = cameraIds != null,
            noCameras = cameraIds?.isEmpty() == true,
            encoderListKnown = codecScan.known,
        )
        val fourK60 = combineModeCheck(
            name = "4K 60 FPS",
            cameraChecks = cameras.map { it.fourK60 },
            encoders = codecScan.encoders,
            cameraListKnown = cameraIds != null,
            noCameras = cameraIds?.isEmpty() == true,
            encoderListKnown = codecScan.known,
        )

        return DiagnosticReport(
            generatedAt = timestamp(),
            device = DeviceReport(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                brand = Build.BRAND.orEmpty(),
                model = Build.MODEL.orEmpty(),
                device = Build.DEVICE.orEmpty(),
                product = Build.PRODUCT.orEmpty(),
                androidRelease = Build.VERSION.RELEASE.orEmpty(),
                apiLevel = Build.VERSION.SDK_INT,
                buildDisplay = Build.DISPLAY.orEmpty(),
                buildId = Build.ID.orEmpty(),
                fingerprint = Build.FINGERPRINT.orEmpty(),
            ),
            cameraListCheck = when {
                cameraIds == null -> CheckResult(
                    "Список камер",
                    SupportStatus.UNKNOWN,
                    "Система не предоставила список камер.",
                )
                cameraIds.isEmpty() -> CheckResult(
                    "Список камер",
                    SupportStatus.NOT_SUPPORTED,
                    "Camera2 не перечислил камеры.",
                )
                else -> CheckResult(
                    "Список камер",
                    SupportStatus.SUPPORTED,
                    "Система перечислила ${cameraIds.size} камер.",
                )
            },
            cameras = cameras,
            concurrentCameras = concurrent,
            encoderListCheck = codecScan.check,
            encoders = codecScan.encoders,
            fourK30 = fourK30,
            fourK60 = fourK60,
            errors = errors.toList(),
        )
    }

    private fun readCamera(
        manager: CameraManager,
        id: String,
        errors: MutableList<DiagnosticError>,
    ): CameraReport {
        val characteristics = manager.getCameraCharacteristics(id)
        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val fpsRanges = characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        val fpsCheck = when {
            fpsRanges == null -> CheckResult(
                "Диапазоны FPS",
                SupportStatus.UNKNOWN,
                "Camera2 не вернул CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES.",
            )
            fpsRanges.isEmpty() -> CheckResult(
                "Диапазоны FPS",
                SupportStatus.NOT_SUPPORTED,
                "Список диапазонов FPS пуст.",
            )
            else -> CheckResult(
                "Диапазоны FPS",
                SupportStatus.SUPPORTED,
                fpsRanges.joinToString { formatRange(it) },
            )
        }

        val outputSizes = if (streamMap == null) {
            errors.add(
                DiagnosticError(
                    timestamp(),
                    "Camera2 / потоки $id",
                    "SCALER_STREAM_CONFIGURATION_MAP отсутствует.",
                ),
            )
            listOf(StreamSizes("Все выходные потоки", SupportStatus.UNKNOWN, emptyList()))
        } else {
            readAvailableStreamSizes(streamMap, errors, id)
        }

        val highSpeed = readHighSpeedVideo(streamMap, errors, id)
        val fourK30 = readCameraMode(
            name = "4K 30 FPS",
            sizeMap = streamMap,
            fpsRanges = fpsRanges,
            highSpeedRangesAtFourK = highSpeed.second,
            fps = FPS_30,
            errors = errors,
            cameraId = id,
        )
        val fourK60 = readCameraMode(
            name = "4K 60 FPS",
            sizeMap = streamMap,
            fpsRanges = fpsRanges,
            highSpeedRangesAtFourK = highSpeed.second,
            fps = FPS_60,
            errors = errors,
            cameraId = id,
        )

        val hardwareLevel = characteristics.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        val capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        val focalLengths = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val apertures = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
        val physicalSize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val pixelArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
        val orientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION)
        val flashAvailable = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)

        val oisModes = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        val eisModes = characteristics.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)

        return CameraReport(
            id = id,
            facing = when (facing) {
                CameraCharacteristics.LENS_FACING_BACK -> "Задняя"
                CameraCharacteristics.LENS_FACING_FRONT -> "Фронтальная"
                CameraCharacteristics.LENS_FACING_EXTERNAL -> "Внешняя"
                null -> "Не удалось определить"
                else -> "Неизвестное значение ($facing)"
            },
            hardwareLevel = hardwareLevel?.let(::hardwareLevelName) ?: "Не удалось определить",
            physicalIds = try {
                characteristics.physicalCameraIds.toList().sorted()
            } catch (exception: Exception) {
                errors.add(error("Camera2 / физические камеры $id", exception))
                emptyList()
            },
            focalLengths = focalLengths?.map { "${decimal(it)} мм" }.orEmpty(),
            apertures = apertures?.map { "f/${decimal(it)}" }.orEmpty(),
            sensorPhysicalSize = physicalSize?.let { "${decimal(it.width)} × ${decimal(it.height)} мм" }
                ?: "Не удалось определить",
            pixelArray = pixelArray?.let { "${it.width} × ${it.height} пикс." }
                ?: "Не удалось определить",
            activeArray = activeArray?.let {
                "${it.width()} × ${it.height()} пикс."
            } ?: "Не удалось определить",
            orientation = orientation?.let { "$it°" } ?: "Не удалось определить",
            flash = when (flashAvailable) {
                true -> "Есть"
                false -> "Нет"
                null -> "Не удалось определить"
            },
            capabilities = capabilities?.map(::capabilityName).orEmpty(),
            capabilitiesCheck = when {
                capabilities == null -> CheckResult(
                    "Возможности Camera2",
                    SupportStatus.UNKNOWN,
                    "REQUEST_AVAILABLE_CAPABILITIES не вернул список.",
                )
                capabilities.isEmpty() -> CheckResult(
                    "Возможности Camera2",
                    SupportStatus.NOT_SUPPORTED,
                    "Список Camera2 capabilities пуст.",
                )
                else -> CheckResult(
                    "Возможности Camera2",
                    SupportStatus.SUPPORTED,
                    "Система объявила ${capabilities.size} возможностей.",
                )
            },
            streamSizes = outputSizes,
            aeFpsRanges = fpsCheck,
            highSpeedVideo = highSpeed.first,
            highSpeedDetails = highSpeed.third,
            opticalStabilization = stabilizationCheck(
                "Оптическая стабилизация (OIS)",
                oisModes,
                CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_OFF,
                CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON,
                "Включена",
            ),
            videoStabilization = stabilizationCheck(
                "Электронная стабилизация видео (EIS)",
                eisModes,
                CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
                CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON,
                "Включена",
            ),
            fourK30 = fourK30,
            fourK60 = fourK60,
        )
    }

    private fun readOutputSizes(
        name: String,
        errors: MutableList<DiagnosticError>,
        cameraId: String,
        read: () -> Array<Size>?,
    ): StreamSizes = try {
        val sizes = read()
        when {
            sizes == null -> StreamSizes(name, SupportStatus.NOT_SUPPORTED, emptyList())
            sizes.isEmpty() -> StreamSizes(name, SupportStatus.NOT_SUPPORTED, emptyList())
            else -> StreamSizes(
                name,
                SupportStatus.SUPPORTED,
                sizes.map { "${it.width} × ${it.height}" }.sortedByDescending { sizeSortKey(it) },
            )
        }
    } catch (exception: Exception) {
        errors.add(error("Camera2 / размеры потоков $cameraId / $name", exception))
        StreamSizes(name, SupportStatus.UNKNOWN, emptyList())
    }

    private fun readAvailableStreamSizes(
        streamMap: StreamConfigurationMap,
        errors: MutableList<DiagnosticError>,
        cameraId: String,
    ): List<StreamSizes> {
        val streams = mutableListOf<StreamSizes>()
        streams.add(
            readOutputSizes("SurfaceTexture / PRIVATE", errors, cameraId) {
                streamMap.getOutputSizes(SurfaceTexture::class.java)
            },
        )
        streams.add(
            readOutputSizes("MediaRecorder", errors, cameraId) {
                streamMap.getOutputSizes(MediaRecorder::class.java)
            },
        )
        streams.add(
            readOutputSizes("MediaCodec", errors, cameraId) {
                streamMap.getOutputSizes(MediaCodec::class.java)
            },
        )
        streams.add(
            readOutputSizes("SurfaceHolder", errors, cameraId) {
                streamMap.getOutputSizes(SurfaceHolder::class.java)
            },
        )

        val outputFormats = try {
            streamMap.outputFormats
        } catch (exception: Exception) {
            errors.add(error("Camera2 / форматы выходных потоков $cameraId", exception))
            null
        }
        if (outputFormats == null) {
            streams.add(StreamSizes("Форматы ImageReader", SupportStatus.UNKNOWN, emptyList()))
        } else if (outputFormats.isEmpty()) {
            streams.add(StreamSizes("Форматы ImageReader", SupportStatus.NOT_SUPPORTED, emptyList()))
        } else {
            outputFormats.distinct().sorted().forEach { format ->
                val name = imageFormatName(format)
                streams.add(
                    readOutputSizes(name, errors, cameraId) {
                        streamMap.getOutputSizes(format)
                    },
                )
            }
        }
        return streams
    }

    private fun imageFormatName(format: Int): String = when (format) {
        ImageFormat.PRIVATE -> "PRIVATE"
        ImageFormat.YUV_420_888 -> "YUV_420_888"
        ImageFormat.JPEG -> "JPEG"
        ImageFormat.RAW_SENSOR -> "RAW_SENSOR"
        ImageFormat.RAW10 -> "RAW10"
        ImageFormat.RAW12 -> "RAW12"
        ImageFormat.DEPTH16 -> "DEPTH16"
        ImageFormat.DEPTH_POINT_CLOUD -> "DEPTH_POINT_CLOUD"
        ImageFormat.Y8 -> "Y8"
        ImageFormat.Y16 -> "Y16"
        else -> "Формат $format"
    }

    private fun readHighSpeedVideo(
        streamMap: StreamConfigurationMap?,
        errors: MutableList<DiagnosticError>,
        cameraId: String,
    ): Triple<CheckResult, List<Range<Int>>?, List<String>> {
        if (streamMap == null) {
            return Triple(
                CheckResult(
                    "Высокоскоростное видео",
                    SupportStatus.UNKNOWN,
                    "Не удалось получить карту потоков.",
                ),
                null,
                emptyList(),
            )
        }
        return try {
            val sizes = streamMap.highSpeedVideoSizes
            if (sizes.isNullOrEmpty()) {
                Triple(
                    CheckResult(
                        "Высокоскоростное видео",
                        SupportStatus.NOT_SUPPORTED,
                        "Camera2 не объявил размеры constrained high-speed video.",
                    ),
                    emptyList(),
                    emptyList(),
                )
            } else {
                val details = sizes.map { size ->
                    val ranges = streamMap.getHighSpeedVideoFpsRangesFor(size)
                    "${size.width} × ${size.height}: ${ranges.joinToString { formatRange(it) }}"
                }
                val fourKRanges = sizes
                    .filter { it.width == FOUR_K_WIDTH && it.height == FOUR_K_HEIGHT }
                    .flatMap { streamMap.getHighSpeedVideoFpsRangesFor(it).toList() }
                Triple(
                    CheckResult(
                        "Высокоскоростное видео",
                        SupportStatus.SUPPORTED,
                        "Система объявила ${sizes.size} размеров для constrained high-speed video.",
                    ),
                    fourKRanges,
                    details,
                )
            }
        } catch (exception: Exception) {
            errors.add(error("Camera2 / high-speed video $cameraId", exception))
            Triple(
                CheckResult(
                    "High-speed video",
                    SupportStatus.UNKNOWN,
                    "Ошибка чтения high-speed характеристик.",
                ),
                null,
                emptyList(),
            )
        }
    }

    private fun readCameraMode(
        name: String,
        sizeMap: StreamConfigurationMap?,
        fpsRanges: Array<Range<Int>>?,
        highSpeedRangesAtFourK: List<Range<Int>>?,
        fps: Int,
        errors: MutableList<DiagnosticError>,
        cameraId: String,
    ): CheckResult {
        if (sizeMap == null) {
            return CheckResult(name, SupportStatus.UNKNOWN, "Карта потоков недоступна.")
        }

        return try {
            if (highSpeedRangesAtFourK.orEmpty().any {
                    it.lower <= fps && it.upper >= fps
                }
            ) {
                return CheckResult(
                    name,
                    SupportStatus.SUPPORTED,
                    "Camera2 объявил поток constrained high-speed 3840 × 2160 с диапазоном, включающим $fps FPS.",
                )
            }

            var outputLookupFailed = false
            val recorderFourK = try {
                sizeMap.getOutputSizes(MediaRecorder::class.java)
                    ?.firstOrNull { it.width == FOUR_K_WIDTH && it.height == FOUR_K_HEIGHT }
            } catch (exception: Exception) {
                outputLookupFailed = true
                errors.add(error("Camera2 / MediaRecorder 4K / камера $cameraId", exception))
                null
            }
            val codecFourK = if (recorderFourK != null) {
                null
            } else {
                try {
                    sizeMap.getOutputSizes(MediaCodec::class.java)
                        ?.firstOrNull { it.width == FOUR_K_WIDTH && it.height == FOUR_K_HEIGHT }
                } catch (exception: Exception) {
                    outputLookupFailed = true
                    errors.add(error("Camera2 / MediaCodec 4K / камера $cameraId", exception))
                    null
                }
            }
            val videoFourK = recorderFourK ?: codecFourK
            if (videoFourK == null) {
                return CheckResult(
                    name,
                    if (outputLookupFailed) SupportStatus.UNKNOWN else SupportStatus.NOT_SUPPORTED,
                    if (outputLookupFailed) {
                        "Не удалось определить 4K-видео-выход MediaRecorder или MediaCodec."
                    } else {
                        "Нет видео-выхода MediaRecorder или MediaCodec размером 3840 × 2160."
                    },
                )
            }

            if (fpsRanges == null) {
                return CheckResult(
                    name,
                    SupportStatus.UNKNOWN,
                    "Camera2 не вернул диапазоны обычной съёмки FPS.",
                )
            }
            val supportsFps = fpsRanges.any { it.lower <= fps && it.upper >= fps }
            if (!supportsFps) {
                return CheckResult(
                    name,
                    SupportStatus.NOT_SUPPORTED,
                    "Нет high-speed диапазона для 4K и в CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES нет диапазона, включающего $fps FPS.",
                )
            }

            val minFrameDuration = if (recorderFourK != null) {
                sizeMap.getOutputMinFrameDuration(MediaRecorder::class.java, recorderFourK)
            } else {
                sizeMap.getOutputMinFrameDuration(MediaCodec::class.java, codecFourK!!)
            }
            if (minFrameDuration <= 0L) {
                return CheckResult(
                    name,
                    SupportStatus.UNKNOWN,
                    "Размер 3840 × 2160 доступен, но Camera2 не сообщил минимальную длительность кадра.",
                )
            }
            val maxFrameDuration = 1_000_000_000L / fps
            if (minFrameDuration <= maxFrameDuration) {
                CheckResult(
                    name,
                    SupportStatus.SUPPORTED,
                    "Поток 3840 × 2160 объявлен; минимальная длительность кадра ${minFrameDuration} нс, диапазон AE включает $fps FPS.",
                )
            } else {
                CheckResult(
                    name,
                    SupportStatus.NOT_SUPPORTED,
                    "Для 3840 × 2160 минимальная длительность кадра ${minFrameDuration} нс; это ниже требуемой частоты $fps FPS.",
                )
            }
        } catch (exception: Exception) {
            errors.add(error("Camera2 / проверка $name / камера $cameraId", exception))
            CheckResult(
                name,
                SupportStatus.UNKNOWN,
                "Ошибка чтения 4K-потока: ${exception.javaClass.simpleName}.",
            )
        }
    }

    private fun readConcurrentCameraSets(
        manager: CameraManager,
        errors: MutableList<DiagnosticError>,
    ): ConcurrentCameraReport {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return ConcurrentCameraReport(
                CheckResult(
                    "Одновременное открытие камер",
                    SupportStatus.UNKNOWN,
                    "CameraManager.concurrentCameraIds доступен начиная с Android 11 (API 30).",
                ),
                emptyList(),
            )
        }
        return try {
            val groups = manager.concurrentCameraIds
                .map { it.toList().sorted() }
                .sortedBy { it.joinToString() }
            ConcurrentCameraReport(
                check = if (groups.isEmpty()) {
                    CheckResult(
                        "Одновременное открытие камер",
                        SupportStatus.NOT_SUPPORTED,
                        "API доступен, но система не объявила наборы concurrent cameras.",
                    )
                } else {
                    CheckResult(
                        "Одновременное открытие камер",
                        SupportStatus.SUPPORTED,
                        "Система объявила ${groups.size} наборов совместного доступа. Это заявление HAL, не проверка фактического открытия потоков.",
                    )
                },
                groups = groups,
            )
        } catch (exception: CameraAccessException) {
            errors.add(error("CameraManager.concurrentCameraIds", exception))
            ConcurrentCameraReport(
                CheckResult(
                    "Одновременное открытие камер",
                    SupportStatus.UNKNOWN,
                    "Система не позволила прочитать наборы concurrent cameras.",
                ),
                emptyList(),
            )
        } catch (exception: Exception) {
            errors.add(error("CameraManager.concurrentCameraIds", exception))
            ConcurrentCameraReport(
                CheckResult(
                    "Одновременное открытие камер",
                    SupportStatus.UNKNOWN,
                    "Не удалось определить наборы concurrent cameras.",
                ),
                emptyList(),
            )
        }
    }

    private data class EncoderScan(
        val known: Boolean,
        val check: CheckResult,
        val encoders: List<EncoderReport>,
    )

    private fun readEncoders(errors: MutableList<DiagnosticError>): EncoderScan {
        val codecInfos = try {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        } catch (exception: Exception) {
            errors.add(error("MediaCodec / список кодеков", exception))
            return EncoderScan(
                false,
                CheckResult(
                    "Видеокодировщики MediaCodec",
                    SupportStatus.UNKNOWN,
                    "Система не предоставила список MediaCodec.",
                ),
                emptyList(),
            )
        }

        val encoders = mutableListOf<EncoderReport>()
        var hadCodecErrors = false
        codecInfos.filter { it.isEncoder }.forEach { info ->
            info.supportedTypes.filter { it.startsWith("video/", ignoreCase = true) }
                .forEach { mime ->
                    try {
                        val capabilities = info.getCapabilitiesForType(mime)
                        val video = capabilities.videoCapabilities
                        val rates = video.supportedFrameRates
                        val profiles = capabilities.profileLevels.map {
                            "${profileName(it.profile)} (level ${it.level})"
                        }.distinct()
                        encoders.add(
                            EncoderReport(
                                name = info.name,
                                mimeType = mime,
                                hardwareAccelerated = info.isHardwareAccelerated,
                                softwareOnly = info.isSoftwareOnly,
                                widthRange = rangeText(video.supportedWidths),
                                heightRange = rangeText(video.supportedHeights),
                                frameRateRange = rates?.let { formatDoubleRange(it) } ?: "Не удалось определить",
                                profiles = profiles,
                                fourK30 = encoderModeCheck(video, "4K 30 FPS", FPS_30),
                                fourK60 = encoderModeCheck(video, "4K 60 FPS", FPS_60),
                            ),
                        )
                    } catch (exception: Exception) {
                        hadCodecErrors = true
                        errors.add(error("MediaCodec / ${info.name} / $mime", exception))
                    }
                }
        }

        return EncoderScan(
            known = !hadCodecErrors,
            check = if (encoders.isEmpty() && hadCodecErrors) {
                CheckResult(
                    "Видеокодировщики MediaCodec",
                    SupportStatus.UNKNOWN,
                    "Список системных кодеков прочитан, но характеристики видеокодировщиков определить не удалось.",
                )
            } else if (encoders.isEmpty()) {
                CheckResult(
                    "Видеокодировщики MediaCodec",
                    SupportStatus.NOT_SUPPORTED,
                    "В списке MediaCodec нет видеокодировщиков.",
                )
            } else if (hadCodecErrors) {
                CheckResult(
                    "Видеокодировщики MediaCodec",
                    SupportStatus.SUPPORTED,
                    "Найдено видеотипов кодировщиков: ${encoders.size}; часть характеристик недоступна, см. журнал ошибок.",
                )
            } else {
                CheckResult(
                    "Видеокодировщики MediaCodec",
                    SupportStatus.SUPPORTED,
                    "Найдено видеотипов кодировщиков: ${encoders.size}. Для каждого показан признак аппаратного ускорения.",
                )
            },
            encoders = encoders.sortedWith(compareBy<EncoderReport> { it.mimeType }.thenBy { it.name }),
        )
    }

    private fun encoderModeCheck(
        video: android.media.MediaCodecInfo.VideoCapabilities,
        name: String,
        fps: Int,
    ): CheckResult = try {
        val supported = video.areSizeAndRateSupported(FOUR_K_WIDTH, FOUR_K_HEIGHT, fps.toDouble())
        CheckResult(
            name,
            if (supported) SupportStatus.SUPPORTED else SupportStatus.NOT_SUPPORTED,
            if (supported) {
                "VideoCapabilities.areSizeAndRateSupported(3840, 2160, $fps) вернул true."
            } else {
                "VideoCapabilities.areSizeAndRateSupported(3840, 2160, $fps) вернул false."
            },
        )
    } catch (exception: Exception) {
        CheckResult(
            name,
            SupportStatus.UNKNOWN,
            "MediaCodec не смог проверить сочетание 3840 × 2160 и $fps FPS: ${exception.javaClass.simpleName}.",
        )
    }

    private fun combineModeCheck(
        name: String,
        cameraChecks: List<CheckResult>,
        encoders: List<EncoderReport>,
        cameraListKnown: Boolean,
        noCameras: Boolean,
        encoderListKnown: Boolean,
    ): CheckResult {
        val cameraSupported = cameraChecks.any { it.status == SupportStatus.SUPPORTED }
        val hardwareEncoders = encoders.filter { it.hardwareAccelerated == true }
        val encoderChecks = hardwareEncoders.map {
            if (name == "4K 30 FPS") it.fourK30 else it.fourK60
        }
        val encoderSupported = encoderChecks.any { it.status == SupportStatus.SUPPORTED }
        if (cameraSupported && encoderSupported) {
            return CheckResult(
                name,
                SupportStatus.SUPPORTED,
                "Есть объявленный Camera2-поток и аппаратный MediaCodec для этого режима. Это предварительная проверка характеристик, не тест записи.",
            )
        }

        val cameraDefinitelyUnsupported = cameraListKnown &&
            (noCameras ||
                (cameraChecks.isNotEmpty() && cameraChecks.none { it.status != SupportStatus.NOT_SUPPORTED }))
        val hardwareAccelerationKnown = encoders.none { it.hardwareAccelerated == null }
        val encoderDefinitelyUnsupported = encoderListKnown &&
            hardwareAccelerationKnown &&
            (hardwareEncoders.isEmpty() || encoderChecks.none { it.status != SupportStatus.NOT_SUPPORTED })
        val noHardwareEncoders = encoderListKnown && hardwareAccelerationKnown && hardwareEncoders.isEmpty()
        if (cameraDefinitelyUnsupported || encoderDefinitelyUnsupported || noHardwareEncoders) {
            val missing = buildList {
                if (!cameraSupported) add("подходящий Camera2-поток")
                if (!encoderSupported) add("аппаратный видеокодировщик")
            }.joinToString(" и ")
            return CheckResult(
                name,
                SupportStatus.NOT_SUPPORTED,
                "Не обнаружено сочетание: $missing.",
            )
        }

        val reason = when {
            !cameraListKnown -> "Список камер недоступен."
            !encoderListKnown -> "Список кодировщиков недоступен."
            !noCameras && cameraChecks.isEmpty() -> "Сведения о камерах не удалось прочитать."
            cameraChecks.isEmpty() -> "Нет данных о камерах."
            else -> "Требуемые характеристики удалось определить не полностью."
        }
        return CheckResult(name, SupportStatus.UNKNOWN, reason)
    }

    private fun stabilizationCheck(
        name: String,
        values: IntArray?,
        offValue: Int,
        onValue: Int,
        onLabel: String,
    ): CheckResult = when {
        values == null -> CheckResult(name, SupportStatus.UNKNOWN, "Camera2 не вернул список режимов.")
        values.isEmpty() -> CheckResult(name, SupportStatus.NOT_SUPPORTED, "Список режимов пуст.")
        values.contains(onValue) -> CheckResult(
            name,
            SupportStatus.SUPPORTED,
            "Доступные режимы: ${values.joinToString { stabilizationModeName(it, offValue, onValue, onLabel) }}.",
        )
        else -> CheckResult(
            name,
            SupportStatus.NOT_SUPPORTED,
            "Система объявила: ${values.joinToString { stabilizationModeName(it, offValue, onValue, onLabel) }}.",
        )
    }

    private fun stabilizationModeName(value: Int, offValue: Int, onValue: Int, onLabel: String): String =
        when (value) {
            offValue -> "Выключена"
            onValue -> onLabel
            2 -> "Стабилизация предпросмотра"
            else -> "Режим $value"
        }

    private fun hardwareLevelName(level: Int): String = when (level) {
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
        else -> "Неизвестное значение ($level)"
    }

    private fun capabilityName(capability: Int): String = when (capability) {
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE -> "BACKWARD_COMPATIBLE"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR -> "MANUAL_SENSOR"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING -> "MANUAL_POST_PROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW -> "RAW"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_PRIVATE_REPROCESSING -> "PRIVATE_REPROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_READ_SENSOR_SETTINGS -> "READ_SENSOR_SETTINGS"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BURST_CAPTURE -> "BURST_CAPTURE"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_YUV_REPROCESSING -> "YUV_REPROCESSING"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT -> "DEPTH_OUTPUT"
        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA -> "LOGICAL_MULTI_CAMERA"
        else -> "Capability $capability"
    }

    private fun profileName(profile: Int): String = when (profile) {
        android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline -> "AVC Baseline"
        android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileMain -> "AVC Main"
        android.media.MediaCodecInfo.CodecProfileLevel.AVCProfileHigh -> "AVC High"
        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain -> "HEVC Main"
        android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 -> "HEVC Main 10"
        else -> "Profile $profile"
    }

    private fun rangeText(range: Range<Int>?): String =
        range?.let { "${it.lower}–${it.upper}" } ?: "Не удалось определить"

    private fun formatRange(range: Range<Int>): String = "${range.lower}–${range.upper} FPS"

    private fun formatDoubleRange(range: Range<Double>): String =
        "${decimal(range.lower)}–${decimal(range.upper)} FPS"

    private fun decimal(value: Number): String = String.format(Locale.US, "%.2f", value.toDouble())
        .trimEnd('0')
        .trimEnd('.')

    private fun sizeSortKey(value: String): Long {
        val parts = value.split(" × ")
        return (parts.getOrNull(0)?.toLongOrNull() ?: 0L) *
            (parts.getOrNull(1)?.substringBefore(' ')?.toLongOrNull() ?: 0L)
    }

    private fun error(component: String, exception: Exception) = DiagnosticError(
        time = timestamp(),
        component = component,
        message = "${exception.javaClass.simpleName}: ${exception.message ?: "без описания"}",
    )

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date())
}
