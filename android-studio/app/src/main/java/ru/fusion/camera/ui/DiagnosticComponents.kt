package ru.fusion.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.fusion.camera.diagnostics.CheckResult
import ru.fusion.camera.diagnostics.SupportStatus

@Composable
fun StatusPill(label: String, status: SupportStatus) {
    val (background, foreground) = when (status) {
        SupportStatus.SUPPORTED -> Color(0xFF2F4936) to Color(0xFFB8F36B)
        SupportStatus.NOT_SUPPORTED -> Color(0xFF442B2A) to Color(0xFFF1786C)
        SupportStatus.UNKNOWN -> Color(0xFF303830) to Color(0xFFB8C3B7)
    }
    Text(
        text = label,
        modifier = Modifier
            .background(background, RoundedCornerShape(20.dp))
            .padding(horizontal = 9.dp, vertical = 6.dp),
        color = foreground,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

@Composable
fun ResultCard(result: CheckResult) {
    val indicator = when (result.status) {
        SupportStatus.SUPPORTED -> Color(0xFFB8F36B)
        SupportStatus.NOT_SUPPORTED -> Color(0xFFF1786C)
        SupportStatus.UNKNOWN -> Color(0xFFB8C3B7)
    }
    Row(
        modifier = Modifier
            .background(Color(0xFF111914).copy(alpha = 0.38f), RoundedCornerShape(13.dp))
            .padding(horizontal = 11.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text("●", color = indicator, style = MaterialTheme.typography.labelSmall)
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(result.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(result.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        StatusPill(result.status.label, result.status)
    }
}
