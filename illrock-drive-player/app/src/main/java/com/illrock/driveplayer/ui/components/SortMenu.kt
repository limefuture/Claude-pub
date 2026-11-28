package com.illrock.driveplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.illrock.driveplayer.sort.SortField
import com.illrock.driveplayer.sort.SortSpec
import com.illrock.driveplayer.ui.theme.IllrockColors

val FILE_SORT_FIELDS = listOf(SortField.NAME, SortField.MODIFIED, SortField.CREATED, SortField.SIZE)

/** Sort icon + menu: field (name / modified / created / size [/ date added]) and direction. */
@Composable
fun SortButton(
    spec: SortSpec,
    onChange: (SortSpec) -> Unit,
    fields: List<SortField> = FILE_SORT_FIELDS,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Rendezés: ${spec.label}") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Rendezés", style = MaterialTheme.typography.labelLarge, color = IllrockColors.TextDim,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            fields.forEach { f ->
                DropdownMenuItem(
                    text = { Text(f.label, fontWeight = if (f == spec.field) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { if (f == spec.field) Icon(Icons.Rounded.Check, null) },
                    onClick = { onChange(spec.copy(field = f)) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Növekvő", fontWeight = if (spec.ascending) FontWeight.Bold else FontWeight.Normal) },
                leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) },
                trailingIcon = { if (spec.ascending) Icon(Icons.Rounded.Check, null) },
                onClick = { onChange(spec.copy(ascending = true)); open = false },
            )
            DropdownMenuItem(
                text = { Text("Csökkenő", fontWeight = if (!spec.ascending) FontWeight.Bold else FontWeight.Normal) },
                leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) },
                trailingIcon = { if (!spec.ascending) Icon(Icons.Rounded.Check, null) },
                onClick = { onChange(spec.copy(ascending = false)); open = false },
            )
        }
    }
}
