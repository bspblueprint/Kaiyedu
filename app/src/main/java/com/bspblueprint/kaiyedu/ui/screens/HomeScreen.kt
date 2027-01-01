package com.bspblueprint.kaiyedu.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.domain.model.DocumentItem
import com.bspblueprint.kaiyedu.ui.theme.CobaltBlue
import com.bspblueprint.kaiyedu.ui.theme.SurfaceDark
import com.bspblueprint.kaiyedu.ui.theme.SurfaceElevated
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FeatureHighlight(
    val id: String,
    val title: String,
    val subtitle: String,
    val color: Color,
    val icon: ImageVector
)

@Composable
fun HomeScreen(
    documents: List<DocumentItem>,
    onOpenDocument: (DocumentItem) -> Unit,
    onImportFileClick: () -> Unit,
    onQuickAction: (String) -> Unit,
    onShareDocument: (DocumentItem) -> Unit,
    onDeleteDocument: (DocumentItem) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }

    val highlights = listOf(
        FeatureHighlight("listen_doc", "Listen Anywhere", "Hands-free audio TTS", Color(0xFF0891B2), Icons.Rounded.Headphones),
        FeatureHighlight("scan_ocr", "Scan to Text", "OCR camera capture", Color(0xFF7C3AED), Icons.Rounded.DocumentScanner),
        FeatureHighlight("sign_pdf", "Sign PDFs", "Draw & place e-sign", Color(0xFFDB2777), Icons.Rounded.Draw),
        FeatureHighlight("edit_pdf", "Edit Unlimited", "Zero page limits", Color(0xFFE11D48), Icons.Rounded.EditDocument),
        FeatureHighlight("edit_convert", "1-Step Convert", "Edit & export PDF", Color(0xFF2563EB), Icons.Rounded.Autorenew),
        FeatureHighlight("translate_doc", "Instant Translate", "12+ languages offline", Color(0xFF0D9488), Icons.Rounded.Translate)
    )

    val filteredDocs = remember(documents, searchQuery) {
        if (searchQuery.isBlank()) documents
        else documents.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 165.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Kaiyedu",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "PDF, Office Viewer, OCR & Audio Suite",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }

                FilledTonalButton(
                    onClick = onImportFileClick,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = CobaltBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open File")
                }
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search PDF, Word, Excel, PowerPoint...", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Text(
                text = "Smart Document Actions",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(highlights) { feature ->
                    Column(
                        modifier = Modifier
                            .width(142.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(SurfaceDark)
                            .clickable { onQuickAction(feature.id) }
                            .padding(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(feature.color),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(feature.icon, contentDescription = null, tint = Color.White)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(feature.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(feature.subtitle, color = TextSecondary, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Documents (${filteredDocs.size})",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (filteredDocs.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(SurfaceDark)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "No documents yet. Tap '+' below or 'Open File' to import PDF, Word, Excel, or PPT.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            items(filteredDocs, key = { it.id }) { doc ->
                DocumentCardRow(
                    item = doc,
                    onClick = { onOpenDocument(doc) },
                    onShare = { onShareDocument(doc) },
                    onDelete = { onDeleteDocument(doc) }
                )
            }
        }
    }
}

@Composable
fun DocumentCardRow(
    item: DocumentItem,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            title = { Text("Delete this file?") },
            text = { Text("${item.name} will be removed for good.") },
            confirmButton = { TextButton(onClick = { askDelete = false; onDelete() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { askDelete = false }) { Text("Cancel") } }
        )
    }

    val dateStr = remember(item.lastModified) {
        SimpleDateFormat("MMM dd, yyyy • HH:mm", Locale.getDefault()).format(Date(item.lastModified))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceElevated)
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(item.type.accentColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = item.type.badge,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = "${item.formattedSize}  •  $dateStr",
                color = TextSecondary,
                fontSize = 12.sp
            )
        }

        IconButton(onClick = onShare) {
            Icon(Icons.Rounded.Share, contentDescription = "Share", tint = TextSecondary, modifier = Modifier.size(20.dp))
        }
        IconButton(onClick = { askDelete = true }) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TextSecondary, modifier = Modifier.size(20.dp))
        }
    }
}
