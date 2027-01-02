package com.bspblueprint.kaiyedu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.domain.model.QuickToolItem
import com.bspblueprint.kaiyedu.ui.theme.SurfaceElevated
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary

@Composable
fun ToolsHubScreen(onToolSelected: (String) -> Unit) {
    val allTools = listOf(
        QuickToolItem("listen_doc", "Listen to Documents", "Read any PDF/Office file aloud anywhere", Color(0xFF0891B2), Icons.Rounded.Headphones),
        QuickToolItem("scan_ocr", "Scan to Editable Text", "Convert camera scans & photos via OCR", Color(0xFF7C3AED), Icons.Rounded.DocumentScanner),
        QuickToolItem("sign_pdf", "Sign PDFs Effortlessly", "Draw once, tap the spot on the page", Color(0xFFDB2777), Icons.Rounded.Draw),
        QuickToolItem("edit_pdf", "Edit PDFs Unlimited", "Add text anywhere on a page", Color(0xFFE11D48), Icons.Rounded.EditNote),
        QuickToolItem("edit_convert", "Edit & Convert in 1 Step", "Edit the text of any file & export PDF", Color(0xFF2563EB), Icons.Rounded.Autorenew),
        QuickToolItem("translate_doc", "Translate Instantly", "Offline translation across 12+ languages", Color(0xFF0D9488), Icons.Rounded.Translate),
        QuickToolItem("compress_pdf", "Compress PDF Size", "Shrink large PDFs with quality presets", Color(0xFFD97706), Icons.Rounded.Compress),
        QuickToolItem("img_to_pdf", "Images to PDF", "Combine multiple photos into one PDF", Color(0xFF9333EA), Icons.Rounded.Image),
        QuickToolItem("open_office", "Office Document Viewer", "Open Word, Excel & PowerPoint files", Color(0xFF16A34A), Icons.Rounded.TableChart),
        QuickToolItem("new_doc", "New document", "Write a Word file, or save it as a PDF", Color(0xFF2563EB), Icons.Rounded.EditNote)
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(14.dp))
        Text("All Document & PDF Tools", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("On-device processing — fast, private, and unlimited", color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(bottom = 165.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(allTools) { tool ->
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(SurfaceElevated)
                        .clickable { onToolSelected(tool.id) }
                        .padding(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(tool.badgeColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(tool.icon, contentDescription = null, tint = Color.White)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(tool.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(tool.subtitle, color = TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}
