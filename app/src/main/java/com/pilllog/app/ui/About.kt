package com.pilllog.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.ImageView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.pm.PackageInfoCompat
import com.pilllog.app.R

private const val PILLLOG_REPOSITORY = "https://github.com/inchigor/PillLog"

@Composable
fun AboutScreen(ui: UiActions) {
    val context = LocalContext.current
    val packageInfo = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val icon = remember(context) { context.packageManager.getApplicationIcon(context.applicationInfo) }

    fun open(path: String) {
        val url = Uri.parse(PILLLOG_REPOSITORY + path)
        val intent = Intent(Intent.ACTION_VIEW, url).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            selector = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            ui.message(R.string.about_no_browser)
        }
    }

    SettingsColumn {
        GroupCard {
            Row(
                Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AndroidView(
                    modifier = Modifier.size(52.dp),
                    factory = { ImageView(it) },
                    update = { it.setImageDrawable(icon) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(
                            R.string.about_version, packageInfo.versionName.orEmpty(),
                            PackageInfoCompat.getLongVersionCode(packageInfo),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        GroupCard {
            SettingRow("GitHub") { open("") }
            RowDivider()
            SettingRow(stringResource(R.string.about_changelog)) { open("/blob/main/CHANGELOG.md") }
            RowDivider()
            SettingRow(stringResource(R.string.about_privacy)) { open("/blob/main/PRIVACY.md") }
            RowDivider()
            SettingRow(stringResource(R.string.about_report_bug)) { open("/issues/new?template=bug_report.md") }
            RowDivider()
            SettingRow(stringResource(R.string.about_license), "GPL-3.0-only") { open("/blob/main/LICENSE") }
        }
    }
}
