package com.bspblueprint.kaiyedu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.domain.model.QuickToolItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateActionBottomSheet(
    onDismiss: () -> Unit,
    onToolSelected: (String) -> Unit
) {
    val officeAndSmart = listOf(
        QuickToolItem("new_doc", "New document", "Write like in Word", Color(0xFF2563EB), Icons.Rounded.EditNote),
        QuickToolItem("scan_ocr", "Scan Text", "OCR camera", Color(0xFF7C3AED), Icons.Rounded.DocumentScanner),
        QuickToolItem("listen_doc", "Listen", "Audio TTS", Color(0xFF0891B2), Icons.Rounded.Headphones),
        QuickToolItem("translate_doc", "Translate", "12+ langs", Color(0xFF0D9488), Icons.Rounded.Translate),
        QuickToolItem("open_office", "View Office", "DOCX/XLSX/PPTX", Color(0xFF4F46E5), Icons.Rounded.FolderOpen)
    )

    val pdfStudio = listOf(
        QuickToolItem("edit_pdf", "Edit PDF", "Unlimited", Color(0xFFE11D48), Icons.Rounded.EditNote),
        QuickToolItem("sign_pdf", "Sign PDF", "E-Signature", Color(0xFFDB2777), Icons.Rounded.Draw),
        QuickToolItem("edit_convert", "1-Step PDF", "Edit+Convert", Color(0xFF2563EB), Icons.Rounded.Autorenew),
        QuickToolItem("compress_pdf", "Compress", "Shrink size", Color(0xFFD97706), Icons.Rounded.Compress),
        QuickToolItem("img_to_pdf", "Img to PDF", "Gallery->PDF", Color(0xFF9333EA), Icons.Rounded.Image)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF222429),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(modifier = Modifier.size(32.dp))
                Text(
                    text = "New & Quick Studio",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color(0xFF9CA3AF)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            CategoryLabel("Office Document & Smart AI")
            ToolIconGrid(items = officeAndSmart) { id ->
                onDismiss()
                onToolSelected(id)
            }

            Spacer(modifier = Modifier.height(18.dp))
            CategoryLabel("PDF Tools & One-Step Conversion")
            ToolIconGrid(items = pdfStudio) { id ->
                onDismiss()
                onToolSelected(id)
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun CategoryLabel(text: String) {
    Text(
        text = text,
        color = Color(0xFF9CA3AF),
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}

@Composable
private fun ToolIconGrid(items: List<QuickToolItem>, onSelect: (String) -> Unit) {
    items.chunked(4).forEach { rowItems ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            rowItems.forEach { item ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(item.id) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(item.badgeColor),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.title,
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = item.title,
                        color = Color(0xFFE5E7EB),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
            repeat(4 - rowItems.size) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}
