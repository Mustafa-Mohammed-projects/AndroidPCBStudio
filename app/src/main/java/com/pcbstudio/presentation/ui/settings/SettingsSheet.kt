package com.pcbstudio.presentation.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.pcbstudio.R
import com.pcbstudio.data.settings.AppSettings
import com.pcbstudio.data.settings.SheetTheme
import com.pcbstudio.engine.render2d.BoardColor
import com.pcbstudio.engine.render2d.Finish

private fun BoardColor.label() = when (this) {
    BoardColor.GREEN -> R.string.color_green; BoardColor.BLUE -> R.string.color_blue; BoardColor.BLACK -> R.string.color_black
    BoardColor.RED -> R.string.color_red; BoardColor.PURPLE -> R.string.color_purple; BoardColor.WHITE -> R.string.color_white
    BoardColor.YELLOW -> R.string.color_yellow
}

/** Bottom sheet with board colour, pad finish, schematic sheet theme and grid options. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(settings: AppSettings, onChange: ((AppSettings) -> AppSettings) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge)

            Text(stringResource(R.string.board_color), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BoardColor.entries.forEach { c ->
                    val chosen = c == settings.boardColor
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(MaterialTheme.shapes.small).clickable { onChange { it.copy(boardColor = c) } }.padding(4.dp)) {
                        Box(Modifier.size(44.dp).shadow(if (chosen) 4.dp else 0.dp, CircleShape).clip(CircleShape)
                            .background(Color(0xFF000000.toInt() or c.mask))
                            .border(BorderStroke(if (chosen) 3.dp else 1.dp,
                                if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline), CircleShape))
                        Text(stringResource(c.label()), style = MaterialTheme.typography.labelSmall,
                            color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Text(stringResource(R.string.finish), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(settings.finish == Finish.GOLD, { onChange { it.copy(finish = Finish.GOLD) } }, { Text(stringResource(R.string.finish_gold)) })
                FilterChip(settings.finish == Finish.SILVER, { onChange { it.copy(finish = Finish.SILVER) } }, { Text(stringResource(R.string.finish_silver)) })
            }

            Text(stringResource(R.string.sheet_theme), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(SheetTheme.AUTO to R.string.sheet_auto, SheetTheme.PAPER to R.string.sheet_paper, SheetTheme.DARK to R.string.sheet_dark)
                    .forEach { (t, label) -> FilterChip(settings.sheet == t, { onChange { it.copy(sheet = t) } }, { Text(stringResource(label)) }) }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.show_grid), style = MaterialTheme.typography.bodyLarge)
                Switch(settings.showGrid, { v -> onChange { it.copy(showGrid = v) } })
            }
        }
    }
}
