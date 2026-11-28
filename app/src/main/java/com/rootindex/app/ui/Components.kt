package com.rootindex.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rootindex.app.data.model.Bucket
import com.rootindex.app.data.model.Status

fun statusColor(s: Status): Color = when (s) {
    Status.CONFIRMED -> Color(0xFF4CAF50)
    Status.LIKELY -> Color(0xFFFFC107)
    Status.MIXED -> Color(0xFFFF9800)
    Status.NOT_POSSIBLE -> Color(0xFFEF5350)
    Status.UNVERIFIED -> Color(0xFF9E9E9E)
}

/** [bucket] null = no reports yet. */
@Composable
fun BucketCard(title: String, subtitle: String?, bucket: Bucket?) {
    val s = bucket?.status ?: Status.UNVERIFIED
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(s.label, color = statusColor(s), fontWeight = FontWeight.SemiBold)
            }
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            Text(
                if (bucket == null || bucket.total == 0) "No reports yet"
                else "${bucket.success} worked, ${bucket.fail} failed (${bucket.total} devices)",
                style = MaterialTheme.typography.bodyMedium
            )
            if (bucket != null && bucket.total in 1..2) {
                Text("Needs at least 3 devices before it counts as community-confirmed.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun KeyValue(k: String, v: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, style = MaterialTheme.typography.bodySmall)
        Text(v.ifBlank { "-" }, style = MaterialTheme.typography.bodyMedium)
    }
}
