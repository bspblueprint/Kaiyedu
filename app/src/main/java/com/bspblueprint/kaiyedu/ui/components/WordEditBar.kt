package com.bspblueprint.kaiyedu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.engine.WordPage
import com.bspblueprint.kaiyedu.ui.theme.CobaltBlue
import com.bspblueprint.kaiyedu.ui.theme.SurfaceDark

private enum class Choices { NONE, STYLE, COLOR, HIGHLIGHT }

private val TEXT_COLORS = listOf("#000000", "#4B5563", "#DC2626", "#EA580C", "#CA8A04", "#16A34A", "#0891B2", "#2563EB", "#7C3AED", "#DB2777")
private val HIGHLIGHTS = listOf("", "#FFFF00", "#00FF00", "#00FFFF", "#FF00FF", "#FF0000", "#C0C0C0")

/** The tools above the keyboard while a Word document is being edited. The choices open in the bar itself, so the keyboard stays. */
@Composable
fun WordEditBar(page: WordPage) {
    var open by remember { mutableStateOf(Choices.NONE) }
    val look = page.look
    fun toggle(what: Choices) { open = if (open == what) Choices.NONE else what }
    Column(modifier = Modifier.fillMaxWidth().background(SurfaceDark)) {
        if (open != Choices.NONE) Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            when (open) {
                Choices.STYLE -> page.styles.forEach { name ->
                    FilterChip(selected = look.style == name, onClick = { page.run("style", name); open = Choices.NONE }, label = { Text(name) })
                }
                Choices.COLOR -> TEXT_COLORS.forEach { c -> Swatch(c) { page.run("color", c); open = Choices.NONE } }
                else -> HIGHLIGHTS.forEach { c ->
                    if (c.isEmpty()) TextButton(onClick = { page.run("highlight", ""); open = Choices.NONE }) { Text("None", color = Color.White) }
                    else Swatch(c) { page.run("highlight", c); open = Choices.NONE }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (page.styles.size > 1) TextButton(onClick = { toggle(Choices.STYLE) }) { Text(look.style.ifEmpty { "Style" }, color = Color.White, fontSize = 13.sp, maxLines = 1) }
            Tool("Bold", Icons.Rounded.FormatBold, look.bold) { page.run("bold") }
            Tool("Italic", Icons.Rounded.FormatItalic, look.italic) { page.run("italic") }
            Tool("Underline", Icons.Rounded.FormatUnderlined, look.underline) { page.run("underline") }
            Tool("Strike through", Icons.Rounded.StrikethroughS, look.strike) { page.run("strike") }
            Tool("Smaller", Icons.Rounded.TextDecrease) { if (look.size > 4) page.run("size", size(look.size - 1)) }
            Text(if (look.size > 0) size(look.size) else "–", color = Color.White, fontSize = 13.sp)
            Tool("Bigger", Icons.Rounded.TextIncrease) { if (look.size > 0 && look.size < 200) page.run("size", size(look.size + 1)) }
            Tool("Text colour", Icons.Rounded.FormatColorText, open == Choices.COLOR) { toggle(Choices.COLOR) }
            Tool("Highlight", Icons.Rounded.BorderColor, open == Choices.HIGHLIGHT) { toggle(Choices.HIGHLIGHT) }
            Tool("Bullets", Icons.Rounded.FormatListBulleted, look.list == "b") { page.run("bullets") }
            Tool("Numbers", Icons.Rounded.FormatListNumbered, look.list == "n") { page.run("numbers") }
            Tool("Left", Icons.Rounded.FormatAlignLeft, look.align == "left") { page.run("align", "left") }
            Tool("Centre", Icons.Rounded.FormatAlignCenter, look.align == "center") { page.run("align", "center") }
            Tool("Right", Icons.Rounded.FormatAlignRight, look.align == "right") { page.run("align", "right") }
            Tool("Both sides", Icons.Rounded.FormatAlignJustify, look.align == "justify") { page.run("align", "justify") }
            TextButton(onClick = { page.run("break") }) { Text("New page", color = Color.White, fontSize = 13.sp, maxLines = 1) }
        }
    }
}

private fun size(pt: Double) = if (pt % 1.0 == 0.0) "${pt.toInt()}" else "$pt"

@Composable
private fun Tool(name: String, icon: ImageVector, on: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) CobaltBlue else Color.Transparent).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(icon, contentDescription = name, tint = Color.White, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Swatch(color: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(color))).border(1.dp, Color(0xFF9CA3AF), CircleShape).clickable { onClick() })
}
