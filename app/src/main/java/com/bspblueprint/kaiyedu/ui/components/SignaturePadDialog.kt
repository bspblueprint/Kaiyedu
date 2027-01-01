package com.bspblueprint.kaiyedu.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Feature 3: Sign PDFs Effortlessly
 * Captures smooth finger/stylus strokes and exports a transparent ARGB_8888 Bitmap.
 */
@Composable
fun SignaturePadDialog(
    onDismiss: () -> Unit,
    onSignatureCaptured: (Bitmap) -> Unit
) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var currentStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var inkColor by remember { mutableStateOf(Color(0xFF1D4ED8)) }
    var canvasWidthPx by remember { mutableFloatStateOf(600f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E2026),
        title = {
            Text("Draw Your E-Signature", color = Color.White, fontWeight = FontWeight.Bold)
        },
        text = {
            Column {
                Text(
                    "Sign inside the box below. Then tap the place on the page where it should go.",
                    color = Color(0xFF9CA3AF),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = inkColor == Color(0xFF1D4ED8),
                        onClick = { inkColor = Color(0xFF1D4ED8) },
                        label = { Text("Royal Blue") }
                    )
                    FilterChip(
                        selected = inkColor == Color.Black,
                        onClick = { inkColor = Color.Black },
                        label = { Text("Classic Black") }
                    )
                    TextButton(onClick = {
                        strokes.clear()
                        currentStroke = emptyList()
                    }) {
                        Text("Clear")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(Color.White, RoundedCornerShape(12.dp))
                        .border(1.dp, Color(0xFF4B5563), RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { offset -> currentStroke = listOf(offset) },
                                onDrag = { change, _ ->
                                    currentStroke = currentStroke + change.position
                                },
                                onDragEnd = {
                                    if (currentStroke.size > 1) {
                                        strokes.add(currentStroke)
                                        currentStroke = emptyList()
                                    }
                                }
                            )
                        }
                ) {
                    canvasWidthPx = size.width.coerceAtLeast(1f)

                    val allStrokes = strokes + listOf(currentStroke)
                    allStrokes.forEach { pts ->
                        if (pts.size > 1) {
                            val path = Path().apply {
                                moveTo(pts.first().x, pts.first().y)
                                pts.drop(1).forEach { lineTo(it.x, it.y) }
                            }
                            drawPath(
                                path = path,
                                color = inkColor,
                                style = Stroke(
                                    width = 6f,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = strokes.isNotEmpty(),
                onClick = {
                    // Cut to the ink and keep its shape: one scale for both directions
                    val points = strokes.flatten()
                    val minX = points.minOf { it.x }; val maxX = points.maxOf { it.x }
                    val minY = points.minOf { it.y }; val maxY = points.maxOf { it.y }
                    val scale = 900f / maxOf(maxX - minX, maxY - minY, canvasWidthPx / 4)
                    val pad = 12f
                    val outW = ((maxX - minX) * scale + 2 * pad).toInt()
                    val outH = ((maxY - minY) * scale + 2 * pad).toInt()
                    val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    val canvas = android.graphics.Canvas(bitmap)
                    val paint = Paint().apply {
                        color = if (inkColor == Color.Black) android.graphics.Color.BLACK else android.graphics.Color.rgb(29, 78, 216)
                        strokeWidth = (6f * scale).coerceIn(5f, 22f)
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                        isAntiAlias = true
                    }
                    strokes.forEach { pts ->
                        for (i in 0 until pts.size - 1) {
                            canvas.drawLine(
                                (pts[i].x - minX) * scale + pad,
                                (pts[i].y - minY) * scale + pad,
                                (pts[i + 1].x - minX) * scale + pad,
                                (pts[i + 1].y - minY) * scale + pad,
                                paint
                            )
                        }
                    }
                    onSignatureCaptured(bitmap)
                }
            ) {
                Text("Apply Signature")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
