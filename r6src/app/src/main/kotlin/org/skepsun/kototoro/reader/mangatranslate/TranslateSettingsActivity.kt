package org.skepsun.kototoro.reader.mangatranslate

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Settings for the English to Arabic page translator. */
class TranslateSettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TranslateSettings.init(this)
        setContent {
            MaterialTheme {
                Surface {
                    TranslateSettingsScreen(this)
                }
            }
        }
    }
}

@Composable
private fun TranslateSettingsScreen(activity: ComponentActivity) {
    var enabled by remember { mutableStateOf(TranslateSettings.isEnabled(activity)) }
    var auto by remember { mutableStateOf(TranslateSettings.isAuto(activity)) }
    var prefetch by remember { mutableStateOf(TranslateSettings.prefetchCount(activity)) }
    var overlay by remember { mutableStateOf(TranslateSettings.isOverlayBackground(activity)) }
    var cacheSize by remember { mutableStateOf(0L) }
    val cache = remember { TranslateCache(activity) }

    LaunchedEffect(Unit) {
        cacheSize = withContext(Dispatchers.IO) { cache.sizeBytes() }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Text("ترجمة الصفحات", style = MaterialTheme.typography.headlineSmall)
        Text(
            "English to Arabic page translation",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
        )
        HorizontalDivider()
        SettingRow(
            title = "ترجمة الصفحات",
            subtitle = "Translate pages from English to Arabic. Off by default.",
            checked = enabled,
        ) { value ->
            enabled = value
            TranslateSettings.setEnabled(activity, value)
        }
        SettingRow(
            title = "ترجمة تلقائية",
            subtitle = "Translate each page as it opens, and keep the next pages ready.",
            checked = auto,
            enabled = enabled,
        ) { value ->
            auto = value
            TranslateSettings.setAuto(activity, value)
        }
        SettingRow(
            title = "تحميل الصفحات التالية",
            subtitle = "Translate the next two pages before you reach them.",
            checked = prefetch > 0,
            enabled = enabled,
        ) { value ->
            prefetch = if (value) 2 else 0
            TranslateSettings.setPrefetchCount(activity, prefetch)
        }
        SettingRow(
            title = "خلفية بيضاء",
            subtitle = "Paint a white box behind the Arabic text.",
            checked = overlay,
            enabled = enabled,
        ) { value ->
            overlay = value
            TranslateSettings.setOverlayBackground(activity, value)
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
        Text(
            "المحرك: Google Lens للتعرف على النص وGoogle Translate للترجمة. مجاني ومن غير مفتاح أو حساب. " +
                "الصفحات تتبعت لجوجل وقت الترجمة.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "Engine: keyless Google Lens OCR plus Google Translate. Free, no key, no account. " +
                "Page images are sent to Google when a page is translated.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
        Text(
            "الصفحات المترجمة: %.1f ميجا".format(cacheSize / (1024f * 1024f)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(
            onClick = {
                cache.clear()
                cacheSize = 0L
            },
            modifier = Modifier.padding(top = 8.dp),
        ) {
            Text("مسح الصفحات المترجمة")
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}
