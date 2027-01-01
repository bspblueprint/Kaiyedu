package com.bspblueprint.kaiyedu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.BuildConfig
import com.bspblueprint.kaiyedu.data.AppSettings
import com.bspblueprint.kaiyedu.domain.model.SupportedLanguage
import com.bspblueprint.kaiyedu.ui.theme.SurfaceDark
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary
import com.bspblueprint.kaiyedu.update.Updater

@Composable
fun SettingsScreen(
    settings: AppSettings, fileCount: Int, fileSize: String,
    onCheck: () -> Unit, onUpdate: () -> Unit, onSpeed: (Float) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 165.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)

        Section("App updates") {
            val update by Updater.state.collectAsState()
            Note("Installed: version ${BuildConfig.VERSION_NAME}")
            if (update.text.isNotEmpty()) Text(update.text, color = Color.White, fontSize = 14.sp)
            val waiting = update.release != null
            Button(onClick = { if (waiting) onUpdate() else onCheck() }, enabled = !update.busy) {
                Text(if (update.busy) "Please wait…" else if (update.file != null) "Install" else if (waiting) "Download and install" else "Check for updates")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check when the app opens", color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = settings.checkUpdates, onCheckedChange = { settings.checkUpdates = it })
            }
        }

        Section("Listening speed") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.75f, 1f, 1.25f, 1.5f).forEach { s ->
                    FilterChip(selected = settings.speed == s, onClick = { settings.speed = s; onSpeed(s) }, label = { Text("${s}x") })
                }
            }
        }

        Section("Translate into") {
            Note("The language that is chosen first when you translate.")
            SupportedLanguage.ALL.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { lang ->
                        FilterChip(selected = settings.translateTo == lang.code, onClick = { settings.translateTo = lang.code }, label = { Text(lang.displayName, fontSize = 12.sp, maxLines = 1) }, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Section("Your files") {
            Text("$fileCount files, $fileSize", color = Color.White, fontSize = 14.sp)
            Note("They are kept inside this app, on this phone only. Uninstalling the app deletes them, so share out the ones you need. Updating keeps them.")
        }

        Section("About") {
            Note("Kaiyedu (கையேடு) means handbook. Everything runs on the phone. It goes online only for update checks with GitHub, and for Google's scanner and translation languages.")
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(SurfaceDark).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun Note(text: String) = Text(text, color = TextSecondary, fontSize = 13.sp, lineHeight = 18.sp)
