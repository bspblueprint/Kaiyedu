package com.bspblueprint.kaiyedu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.engine.TextChange
import com.bspblueprint.kaiyedu.ui.theme.SurfaceDark
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary

enum class PageAction { ROTATE, UP, DOWN, DELETE }

class EditTool(val name: String, val icon: ImageVector, val onClick: () -> Unit)

/** The tools at the bottom while a PDF is being edited: for the selected text, or for the page. */
@Composable
fun PdfEditBar(title: String, tools: List<EditTool>) {
    Column(modifier = Modifier.fillMaxWidth().background(SurfaceDark).padding(vertical = 8.dp)) {
        Text(title, color = TextSecondary, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        LazyRow(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(tools) { tool ->
                Column(
                    modifier = Modifier.width(78.dp).clip(RoundedCornerShape(12.dp)).clickable { tool.onClick() }.padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(tool.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(tool.name, color = Color.White, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

/** Page number and page tools, shown above each page while editing. */
@Composable
fun PageTools(index: Int, count: Int, onAction: (PageAction) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
        Text("Page ${index + 1}", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        IconButton(onClick = { onAction(PageAction.ROTATE) }) { Icon(Icons.Rounded.RotateRight, contentDescription = "Turn page", tint = TextSecondary, modifier = Modifier.size(20.dp)) }
        IconButton(onClick = { onAction(PageAction.UP) }, enabled = index > 0) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move page up", tint = TextSecondary, modifier = Modifier.size(20.dp)) }
        IconButton(onClick = { onAction(PageAction.DOWN) }, enabled = index < count - 1) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move page down", tint = TextSecondary, modifier = Modifier.size(20.dp)) }
        IconButton(onClick = { onAction(PageAction.DELETE) }, enabled = count > 1) { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete page", tint = TextSecondary, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
fun EditTextDialog(text: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var words by remember { mutableStateOf(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Edit text", color = Color.White, fontWeight = FontWeight.Bold) },
        text = { OutlinedTextField(value = words, onValueChange = { words = it }, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(enabled = words.isNotBlank() && words != text, onClick = { onDone(words) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun FormatDialog(onDismiss: () -> Unit, onDone: (TextChange) -> Unit) {
    var weight by remember { mutableStateOf<Boolean?>(null) }
    var slant by remember { mutableStateOf<Boolean?>(null) }
    var color by remember { mutableStateOf<Int?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = { Text("Format", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = weight == true, onClick = { weight = if (weight == true) null else true }, label = { Text("Bold") })
                    FilterChip(selected = weight == false, onClick = { weight = if (weight == false) null else false }, label = { Text("Not bold") })
                    FilterChip(selected = slant == true, onClick = { slant = if (slant == true) null else true }, label = { Text("Italic") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(0x000000, 0xDC2626, 0x2563EB, 0x16A34A, 0xEA580C, 0xFFFFFF).forEach { c ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF000000L or c.toLong()))
                                .border(if (color == c) 3.dp else 1.dp, if (color == c) Color(0xFF38BDF8) else Color(0xFF6B7280), CircleShape)
                                .clickable { color = if (color == c) null else c }
                        )
                    }
                }
            }
        },
        confirmButton = { Button(enabled = weight != null || slant != null || color != null, onClick = { onDone(TextChange(bold = weight, italic = slant, color = color)) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
