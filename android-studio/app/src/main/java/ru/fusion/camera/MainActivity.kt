package ru.fusion.camera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.fusion.camera.diagnostics.CameraDiagnostics
import ru.fusion.camera.diagnostics.ConcurrentCameraReport
import ru.fusion.camera.diagnostics.DiagnosticError
import ru.fusion.camera.diagnostics.DiagnosticReport
import ru.fusion.camera.diagnostics.SupportStatus
import ru.fusion.camera.diagnostics.toJson
import ru.fusion.camera.ui.FusionTheme
import ru.fusion.camera.ui.ResultCard
import ru.fusion.camera.ui.StatusPill
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            FusionTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    FusionDiagnosticsScreen()
                }
            }
        }
    }
}

private enum class ScreenTab(val title: String) {
    DIAGNOSTICS("Диагностика"),
    PLAN("План Fusion"),
}

@Composable
private fun FusionDiagnosticsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedTab by remember { mutableStateOf(ScreenTab.DIAGNOSTICS) }
    var report by remember { mutableStateOf<DiagnosticReport?>(null) }
    var isScanning by remember { mutableStateOf(false) }
    var localErrors by remember { mutableStateOf(emptyList<DiagnosticError>()) }
    var pendingReport by remember { mutableStateOf("") }

    fun runScan() {
        isScanning = true
        localErrors = emptyList()
        scope.launch {
            try {
                report = withContext(Dispatchers.IO) {
                    CameraDiagnostics.collect(context.applicationContext)
                }
            } catch (exception: Exception) {
                localErrors = localErrors + DiagnosticError(
                    time = timestamp(),
                    component = "Запуск диагностики",
                    message = "${exception.javaClass.simpleName}: ${exception.message ?: "без описания"}",
                )
                Toast.makeText(context, "Диагностика завершилась ошибкой", Toast.LENGTH_LONG).show()
            } finally {
                isScanning = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            runScan()
        } else {
            localErrors = localErrors + DiagnosticError(
                time = timestamp(),
                component = "Разрешение камеры",
                message = "Пользователь не разрешил доступ CAMERA. Данные Camera2 не запрашивались.",
            )
        }
    }

    val reportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            try {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Не удалось открыть выбранный файл.")
                output.use { it.write(pendingReport.toByteArray(Charsets.UTF_8)) }
                Toast.makeText(context, "Диагностический отчёт сохранён", Toast.LENGTH_LONG).show()
            } catch (exception: Exception) {
                localErrors = localErrors + DiagnosticError(
                    time = timestamp(),
                    component = "Сохранение отчёта",
                    message = "${exception.javaClass.simpleName}: ${exception.message ?: "без описания"}",
                )
                Toast.makeText(context, "Не удалось сохранить отчёт", Toast.LENGTH_LONG).show()
            }
        }
    }

    val allErrors = report?.errors.orEmpty() + localErrors

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AppHeader()
        TabSelector(selected = selectedTab, onSelect = { selectedTab = it })

        if (selectedTab == ScreenTab.DIAGNOSTICS) {
            DiagnosticSummary(
                report = report,
                scanning = isScanning,
                canSaveErrorReport = localErrors.isNotEmpty(),
                onScan = {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        runScan()
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onSave = {
                    val currentReport = report
                    if (currentReport != null) {
                        pendingReport = currentReport.toJson()
                        reportLauncher.launch("fusion-diagnostics.json")
                    } else if (localErrors.isNotEmpty()) {
                        pendingReport = errorReportJson(localErrors)
                        reportLauncher.launch("fusion-diagnostics.json")
                    }
                },
            )

            if (report != null) {
                DeviceDetails(report!!)
                SectionHeading("Камеры Camera2", "${report!!.cameras.size} обнаружено")
                if (report!!.cameras.isEmpty()) {
                    EmptyState(
                        title = "Камеры не перечислены",
                        detail = report!!.cameraListCheck.details,
                    )
                } else {
                    report!!.cameras.forEach { camera ->
                        CameraCard(camera)
                    }
                }
                ConcurrentCard(report!!.concurrentCameras)
                SectionHeading("Видеокодировщики MediaCodec", "${report!!.encoders.size} типов")
                if (report!!.encoders.isEmpty()) {
                    EmptyState(
                        title = "Видеокодировщики не перечислены",
                        detail = report!!.encoderListCheck.details,
                    )
                } else {
                    report!!.encoders.forEach { encoder ->
                        EncoderCard(encoder)
                    }
                }
                SectionHeading("Сочетание для будущей съёмки")
                ResultCard(report!!.fourK30)
                ResultCard(report!!.fourK60)
            } else {
                BeforeScanCard()
            }

            ErrorLog(errors = allErrors)
            Text(
                text = "Профиль проверки: Realme XT (RMX1921), Android 11 / ColorOS 11, RMX1921_11_F.03. Фактические характеристики считываются только с устройства и не предполагаются заранее.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            FusionPlanScreen()
        }

        Text(
            text = "FUSION · ДИАГНОСТИЧЕСКАЯ ВЕРСИЯ",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun AppHeader() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primary,
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(
                text = "F",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
        }
        Spacer(Modifier.width(11.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "FUSION",
                style = MaterialTheme.typography.labelLarge,
                letterSpacing = MaterialTheme.typography.labelLarge.letterSpacing,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Лаборатория камеры",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        StatusPill("ЭТАП 01", SupportStatus.UNKNOWN)
    }
}

@Composable
private fun TabSelector(selected: ScreenTab, onSelect: (ScreenTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.large)
            .padding(4.dp),
    ) {
        ScreenTab.entries.forEach { tab ->
            val active = tab == selected
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Tab) { onSelect(tab) },
                color = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    text = tab.title,
                    modifier = Modifier.padding(vertical = 11.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun DiagnosticSummary(
    report: DiagnosticReport?,
    scanning: Boolean,
    canSaveErrorReport: Boolean,
    onScan: () -> Unit,
    onSave: () -> Unit,
) {
    val status = report?.cameraListCheck?.status ?: SupportStatus.UNKNOWN
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Проверка возможностей", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                Text(
                    text = report?.let { "Снимок данных: ${it.generatedAt}" }
                        ?: "Здесь будут только данные, прочитанные с устройства",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(status.label.uppercase(Locale("ru")), status)
        }
        if (report != null) {
            Spacer(Modifier.height(11.dp))
            ResultCard(report.cameraListCheck)
            ResultCard(report.encoderListCheck)
        } else {
            Spacer(Modifier.height(7.dp))
            Text(
                "Пока нет измерений. Запустите проверку, чтобы запросить разрешение и прочитать Camera2 и MediaCodec.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onScan,
            enabled = !scanning,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            if (scanning) {
                CircularProgressIndicator(
                    modifier = Modifier.width(18.dp).height(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text("Читаю характеристики…")
            } else {
                Text(if (report == null) "Запустить диагностику" else "Обновить диагностику")
            }
        }
        OutlinedButton(
            onClick = onSave,
            enabled = (report != null || canSaveErrorReport) && !scanning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (report == null) "Сохранить отчёт об ошибке" else "Сохранить диагностический отчёт")
        }
    }
}

@Composable
private fun BeforeScanCard() {
    InfoCard {
        SectionHeading("Что проверяется")
        BulletText("Физические камеры, характеристики датчиков и наборы физических ID")
        BulletText("Размеры выходных потоков, диапазоны FPS и ограниченный высокоскоростной режим")
        BulletText("OIS, EIS, уровни и возможности Camera2")
        BulletText("Одновременные наборы камер, заявленные CameraManager")
        BulletText("Видеокодировщики MediaCodec, аппаратные признаки, размеры и частоты")
        Text(
            "Списки режимов читаются из Camera2/HAL. Отсутствие данных не считается поддержкой.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeviceDetails(report: DiagnosticReport) {
    InfoCard {
        SectionHeading("Идентификатор устройства")
        KeyValue("Модель", "${report.device.manufacturer} ${report.device.model}")
        KeyValue("Кодовое имя / продукт", "${report.device.device} / ${report.device.product}")
        KeyValue("Android / API", "${report.device.androidRelease} / ${report.device.apiLevel}")
        KeyValue("Сборка", report.device.buildDisplay)
        KeyValue("Build ID", report.device.buildId)
    }
}

@Composable
private fun CameraCard(camera: ru.fusion.camera.diagnostics.CameraReport) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Камера ${camera.id}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            StatusPill(camera.hardwareLevel, SupportStatus.UNKNOWN)
        }
        KeyValue("Направление / сенсор", "${camera.facing} · ${camera.sensorPhysicalSize}")
        KeyValue("Матрица / активная область", "${camera.pixelArray} · ${camera.activeArray}")
        KeyValue("Поворот / вспышка", "${camera.orientation} · ${camera.flash}")
        KeyValue("Фокусное расстояние", camera.focalLengths.ifEmpty { listOf("Не удалось определить") }.joinToString())
        KeyValue("Диафрагма", camera.apertures.ifEmpty { listOf("Не удалось определить") }.joinToString())
        KeyValue("Физические ID", camera.physicalIds.ifEmpty { listOf("Не объявлены") }.joinToString())

        SectionHeading("Возможности Camera2")
        ResultCard(camera.capabilitiesCheck)
        if (camera.capabilities.isEmpty()) {
            Text(
                if (camera.capabilitiesCheck.status == SupportStatus.UNKNOWN) {
                    "Не удалось определить"
                } else {
                    "Список пуст"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(camera.capabilities.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
        }

        SectionHeading("Диапазоны кадров и стабилизация")
        ResultCard(camera.aeFpsRanges)
        ResultCard(camera.highSpeedVideo)
        if (camera.highSpeedDetails.isNotEmpty()) {
            ExpandableDetails("Размеры high-speed video", camera.highSpeedDetails)
        }
        ResultCard(camera.opticalStabilization)
        ResultCard(camera.videoStabilization)

        SectionHeading("Выходные размеры потоков")
        camera.streamSizes.forEach { sizes ->
            StreamSizeRow(sizes)
        }

        SectionHeading("Проверка режимов")
        ResultCard(camera.fourK30)
        ResultCard(camera.fourK60)
    }
}

@Composable
private fun ConcurrentCard(report: ConcurrentCameraReport) {
    InfoCard {
        SectionHeading("Одновременный доступ к камерам")
        ResultCard(report.check)
        if (report.groups.isNotEmpty()) {
            report.groups.forEachIndexed { index, ids ->
                KeyValue("Набор ${index + 1}", ids.joinToString(" + "))
            }
        }
        Text(
            "Эти наборы сообщает система. Диагностическая версия не открывает камеры одновременно и не обещает, что любая комбинация форматов будет работать.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EncoderCard(encoder: ru.fusion.camera.diagnostics.EncoderReport) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(encoder.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            StatusPill(
                when (encoder.hardwareAccelerated) {
                    true -> "АППАРАТНЫЙ"
                    false -> "НЕ АППАРАТНЫЙ"
                    null -> "НЕИЗВЕСТНО"
                },
                when (encoder.hardwareAccelerated) {
                    true -> SupportStatus.SUPPORTED
                    false -> SupportStatus.NOT_SUPPORTED
                    null -> SupportStatus.UNKNOWN
                },
            )
        }
        KeyValue("Тип", encoder.mimeType)
        KeyValue("Диапазон размеров", "${encoder.widthRange} × ${encoder.heightRange}")
        KeyValue("Диапазон FPS", encoder.frameRateRange)
        KeyValue("Профили", encoder.profiles.ifEmpty { listOf("Не указаны") }.joinToString())
        ResultCard(encoder.fourK30)
        ResultCard(encoder.fourK60)
    }
}

@Composable
private fun FusionPlanScreen() {
    InfoCard {
        Text("Целевая схема Fusion", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "Это план следующих этапов, а не обещание функций телефона. Диагностическая сборка не записывает видео.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RoadmapItem("01", "Auto — режим по умолчанию", "Выбирает только сочетания камеры и кодировщика, подтверждённые системой.")
        RoadmapItem("02", "Manual — дополнительный режим", "Ручной выбор параметров появится после подтверждения доступных режимов.")
        RoadmapItem("03", "4K 30 FPS — предпочтение", "Режим предлагается только если поток и аппаратный MediaCodec это объявляют.")
        RoadmapItem("04", "60 FPS — экспериментально", "Нужны реальный 60-FPS поток и аппаратный энкодер. Интерполяция не будет выдаваться за настоящие кадры.")
        RoadmapItem("05", "Видео — только на SD-карту", "Пользователь выберет папку через системное окно. При отсутствии выбранной SD-карты запись будет заблокирована, без внутренней памяти.")
    }
    InfoCard {
        SectionHeading("Правило проверки 60 FPS")
        BulletText("Совпадает поток Camera2 3840 × 2160 с частотой 60 FPS.")
        BulletText("Хотя бы один MediaCodec с аппаратным ускорением принимает 3840 × 2160 при 60 FPS.")
        BulletText("Одновременная работа камер показывается отдельно по наборам, объявленным Android.")
        BulletText("Склейка нескольких камер не создаёт новых временных кадров и не заменяет поток 60 FPS.")
    }
}

@Composable
private fun RoadmapItem(number: String, title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(number, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ErrorLog(errors: List<DiagnosticError>) {
    InfoCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("Журнал ошибок")
            Spacer(Modifier.weight(1f))
            Text(
                errors.size.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (errors.isEmpty()) {
            Text("Ошибок нет", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            errors.asReversed().forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(entry.component, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    Text(entry.message, style = MaterialTheme.typography.bodySmall)
                    Text(entry.time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StreamSizeRow(item: ru.fusion.camera.diagnostics.StreamSizes) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            StatusPill(item.status.label, item.status)
        }
        Text(
            item.sizes.ifEmpty { listOf(item.status.label) }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ExpandableDetails(title: String, details: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        details.forEach { line ->
            Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun EmptyState(title: String, detail: String) {
    InfoCard {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SectionHeading(title: String, trailing: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun KeyValue(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.42f))
        Text(value, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.58f))
    }
}

@Composable
private fun BulletText(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
        Text("•", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Black)
        Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

private fun timestamp(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US).format(Date())

private fun errorReportJson(errors: List<DiagnosticError>): String = JSONObject().apply {
    put("generatedAt", timestamp())
    put("status", SupportStatus.UNKNOWN.label)
    put(
        "errors",
        JSONArray().apply {
            errors.forEach { entry ->
                put(
                    JSONObject()
                        .put("time", entry.time)
                        .put("component", entry.component)
                        .put("message", entry.message),
                )
            }
        },
    )
}.toString(2)
