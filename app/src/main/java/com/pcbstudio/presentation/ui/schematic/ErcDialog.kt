package com.pcbstudio.presentation.ui.schematic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pcbstudio.R
import com.pcbstudio.domain.model.Design
import com.pcbstudio.domain.model.Point
import com.pcbstudio.engine.drc.ElectricalRuleChecker
import com.pcbstudio.engine.drc.ErcCode
import com.pcbstudio.engine.drc.ErcIssue
import com.pcbstudio.engine.drc.ErcSeverity
import com.pcbstudio.presentation.icons.AppIcons

@Composable
private fun ercText(issue: ErcIssue): String {
    val a = issue.args
    return when (issue.code) {
        ErcCode.UNCONNECTED_PIN -> stringResource(R.string.erc_unconnected_pin, a[0], a[1])
        ErcCode.DANGLING_NET -> stringResource(R.string.erc_dangling, a[0], a[1])
        ErcCode.LABEL_CONFLICT -> stringResource(R.string.erc_label_conflict, a[0], a[1])
        ErcCode.LONELY_LABEL -> stringResource(R.string.erc_lonely_label, a[0])
        ErcCode.NO_GROUND -> stringResource(R.string.erc_no_ground)
        ErcCode.UNKNOWN_PART -> stringResource(R.string.erc_unknown_part, a[0], a[1])
        ErcCode.NO_PARTS -> stringResource(R.string.erc_no_parts)
    }
}

/** Lists the findings of the electrical rules check. Tap one to jump to it on the sheet. */
@Composable
fun ErcDialog(design: Design, onDismiss: () -> Unit, onGoTo: (Point) -> Unit) {
    val issues = remember(design.schematic) { ElectricalRuleChecker.check(design) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.erc_title)) },
        text = {
            Column {
                if (issues.isEmpty()) Text(stringResource(R.string.erc_clean))
                else LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(issues) { issue ->
                        Row(Modifier.fillMaxWidth().clickable { onGoTo(issue.at) }.padding(vertical = 8.dp), verticalAlignment = Alignment.Top) {
                            Icon(AppIcons.Warning, null,
                                tint = if (issue.severity == ErcSeverity.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary)
                            Text(ercText(issue), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Text(stringResource(R.string.erc_note), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("OK") } },
    )
}
