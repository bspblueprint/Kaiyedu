package com.bspblueprint.kaiyedu.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bspblueprint.kaiyedu.ui.theme.CobaltBlue
import com.bspblueprint.kaiyedu.ui.theme.SkyAccent
import com.bspblueprint.kaiyedu.ui.theme.TextSecondary

enum class NavTab(val label: String, val filled: ImageVector, val outlined: ImageVector) {
    HOME("Home", Icons.Rounded.Home, Icons.Outlined.Home),
    FILES("Files", Icons.Rounded.Folder, Icons.Outlined.Folder),
    SCAN("Scan", Icons.Rounded.DocumentScanner, Icons.Outlined.DocumentScanner),
    TOOLS("Tools", Icons.Rounded.GridView, Icons.Outlined.GridView),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
}

@Composable
fun FloatingBottomNavigationWithFab(
    selectedTab: NavTab,
    onTabSelected: (NavTab) -> Unit,
    onPlusClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.End
    ) {
        // Prominent Blue '+' Action Button matching reference screenshot
        FloatingActionButton(
            onClick = onPlusClick,
            shape = CircleShape,
            containerColor = CobaltBlue,
            contentColor = Color.White,
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp),
            modifier = Modifier.size(60.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Create or Convert",
                modifier = Modifier.size(30.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Floating Pill Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .clip(CircleShape)
                .background(Color(0xFF212328))
                .border(1.dp, Color(0xFF33363E), CircleShape)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavTab.entries.forEach { tab ->
                val active = tab == selectedTab
                val pillBg = if (active) Color(0xFF30343D) else Color.Transparent
                val tint = if (active) SkyAccent else TextSecondary

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(pillBg)
                        .clickable { onTabSelected(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (active) tab.filled else tab.outlined,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}
