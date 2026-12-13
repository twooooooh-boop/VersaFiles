package com.versa.files

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
private fun LabelText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
    )
}

@Composable
private fun ChipRow(
    options: List<String>,
    selected: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEachIndexed { i, label ->
            FilterChip(
                selected = i == selected,
                onClick = { onSelect(i) },
                enabled = enabled,
                label = { Text(label) }
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    WithDivider(start = 16.dp) {
Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
}

@Composable
private fun ColorSwatch(
    selected: Boolean,
    onClick: () -> Unit,
    background: Modifier,
    icon: ImageVector? = null
) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .then(background)
            .then(
                if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                else Modifier
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: FileManagerViewModel) {
    BackHandler { vm.closePage() }
    val s = vm.settings

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = vm::closePage) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            OutlinedButton(
                onClick = { vm.openAssociations() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("Choose which app opens each file type") }

            SectionTitle("Appearance")
            LabelText("Theme")
            ChipRow(ThemeMode.entries.map { it.label }, s.themeMode.ordinal) { i ->
                vm.updateSettings { it.copy(themeMode = ThemeMode.entries[i]) }
            }
            SwitchRow("AMOLED black", "Pure black background in dark theme", s.amoled) { v ->
                vm.updateSettings { it.copy(amoled = v) }
            }
            LabelText("Color")
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ColorSwatch(
                        selected = s.palette == -1,
                        onClick = { vm.updateSettings { it.copy(palette = -1) } },
                        background = Modifier.background(MaterialTheme.colorScheme.primary),
                        icon = Icons.Default.AutoAwesome
                    )
                }
                Palettes.forEachIndexed { i, p ->
                    ColorSwatch(
                        selected = s.palette == i,
                        onClick = { vm.updateSettings { it.copy(palette = i) } },
                        background = Modifier.background(p.seed)
                    )
                }
                ColorSwatch(
                    selected = s.palette == -2,
                    onClick = { vm.updateSettings { it.copy(palette = -2) } },
                    background = Modifier.background(
                        Brush.sweepGradient(
                            listOf(
                                Color.Red, Color.Yellow, Color.Green,
                                Color.Cyan, Color.Blue, Color.Magenta, Color.Red
                            )
                        )
                    ),
                    icon = Icons.Default.Palette
                )
            }
            Text(
                when {
                    s.palette == -1 -> "Material You (follows your wallpaper)"
                    s.palette == -2 -> "Custom color"
                    s.palette in Palettes.indices -> Palettes[s.palette].name
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 4.dp)
            )
            if (s.palette == -2) {
                LabelText("Custom hue")
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                (0..6).map { hslColor(it * 60f, 0.8f, 0.5f) }
                            )
                        )
                )
                Slider(
                    value = s.customHue,
                    onValueChange = { h -> vm.updateSettings { it.copy(customHue = h, palette = -2) } },
                    valueRange = 0f..360f,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            LabelText("Corner style")
            ChipRow(listOf("Sharp", "Rounded", "Extra round"), s.corners) { i ->
                vm.updateSettings { it.copy(corners = i) }
            }

            SectionTitle("File list")
            LabelText("Folder view")
            ChipRow(listOf("List", "Grid"), vm.viewMode.ordinal) { i ->
                vm.changeViewMode(ViewMode.entries[i])
            }
            LabelText("Category view (Images, Videos, Audio, ...)")
            ChipRow(listOf("List", "Grid"), vm.catViewMode.ordinal) { i ->
                vm.changeCatViewMode(ViewMode.entries[i])
            }
            LabelText("Sort by")
            ChipRow(SortBy.entries.map { it.label.replaceFirstChar { c -> c.uppercase() } }, vm.sortBy.ordinal) { i ->
                vm.setSortOrder(SortBy.entries[i], vm.ascending)
            }
            SwitchRow("Ascending order", null, vm.ascending) { v ->
                vm.setSortOrder(vm.sortBy, v)
            }
            SwitchRow("Folders first", null, s.foldersFirst) { v ->
                vm.updateSettings(refreshList = true) { it.copy(foldersFirst = v) }
            }
            SwitchRow("Show hidden files", "Files and folders starting with a dot", vm.showHidden) {
                vm.toggleHidden()
            }
            LabelText("Row density")
            ChipRow(listOf("Compact", "Comfortable", "Spacious"), s.density) { i ->
                vm.updateSettings { it.copy(density = i) }
            }
            LabelText("Thumbnail size")
            ChipRow(listOf("Small", "Medium", "Large"), s.thumbSize) { i ->
                vm.updateSettings { it.copy(thumbSize = i) }
            }
            SwitchRow("Show thumbnails", "Turn off for the fastest scrolling", s.showThumbs) { v ->
                vm.updateSettings { it.copy(showThumbs = v) }
            }
            LabelText("Show thumbnails for")
            listOf(
                "Images" to 1,
                "Videos" to 2,
                "Audio cover art" to 4,
                "App icons (APK)" to 8,
                "PDF first page" to 16
            ).forEach { (label, bit) ->
                SwitchRow(label, null, (s.thumbMask and bit) != 0) { v ->
                    vm.updateSettings {
                        it.copy(thumbMask = if (v) it.thumbMask or bit else it.thumbMask and bit.inv())
                    }
                }
            }
            SwitchRow("Show file sizes", null, s.showSizes) { v ->
                vm.updateSettings { it.copy(showSizes = v) }
            }
            SwitchRow("Show dates", null, s.showDates) { v ->
                vm.updateSettings { it.copy(showDates = v) }
            }
            LabelText("Date format")
            ChipRow(DateStyle.entries.map { it.label }, s.dateStyle.ordinal) { i ->
                vm.updateSettings { it.copy(dateStyle = DateStyle.entries[i]) }
            }
            LabelText("Size units")
            ChipRow(listOf("Binary (1024)", "Decimal (1000)"), if (s.binaryUnits) 0 else 1) { i ->
                vm.updateSettings { it.copy(binaryUnits = i == 0) }
            }

            SectionTitle("Home screen")
            LabelText("Start in")
            ChipRow(StartLocation.entries.map { it.label }, s.startLocation.ordinal) { i ->
                vm.updateSettings { it.copy(startLocation = StartLocation.entries[i]) }
            }
            SwitchRow("Recent files", null, s.showRecent) { v ->
                vm.updateSettings { it.copy(showRecent = v) }
            }
            SwitchRow("Categories", null, s.showCategories) { v ->
                vm.updateSettings { it.copy(showCategories = v) }
            }
            SwitchRow("Quick access", null, s.showQuickAccess) { v ->
                vm.updateSettings { it.copy(showQuickAccess = v) }
            }

            SectionTitle("Behavior")
            SwitchRow(
                "Ask before deleting",
                "When off, deleted items go straight to trash",
                s.confirmDelete
            ) { v -> vm.updateSettings { it.copy(confirmDelete = v) } }
            SwitchRow(
                "Confirm important actions",
                "Ask before clean-ups, restores, resets, replacing files and stopping operations",
                s.confirmDangerous
            ) { v -> vm.updateSettings { it.copy(confirmDangerous = v) } }
            LabelText("Text editor font size: ${s.editorFontSize} sp")
            Slider(
                value = s.editorFontSize.toFloat(),
                onValueChange = { v -> vm.updateSettings { it.copy(editorFontSize = v.roundToInt()) } },
                valueRange = 11f..22f,
                steps = 10,
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            SectionTitle("Opening files")
            SwitchRow(
                "Ask which app to use",
                "Show the Open with list (JUST ONCE / ALWAYS) when you tap a file",
                s.askOpenWith
            ) { v ->
                vm.updateSettings { it.copy(askOpenWith = v) }
                vm.showMessage(
                    if (v) "VersaFiles will ask which app to use"
                    else "Files open with your saved or first choice"
                )
            }
            LabelText("Built-in text editor opens files up to")
            val editorOptions = listOf(100, 200, 500, 1000)
            ChipRow(
                listOf("100 KB", "200 KB", "500 KB", "1 MB"),
                editorOptions.indexOf(s.editorMaxKb).coerceAtLeast(0)
            ) { i -> vm.updateSettings { it.copy(editorMaxKb = editorOptions[i]) } }
            Text(
                "Bigger files, binary files and files with giant lines open in a safe read-only viewer.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)
            )
            OutlinedButton(
                onClick = { vm.openAssociations() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("File associations (choose an app per file type)") }
            LabelText("Always-open choices")
            val defaults = SharedState.defaults
            if (defaults.isEmpty()) {
                Text(
                    "None yet. Choose ALWAYS in the Open with list to set one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            } else {
                val list = defaults.entries.sortedBy { it.key }
                list.forEachIndexed { i, entry ->
                    GroupedRow(i == 0, i == list.lastIndex, null, 72.dp) {
                        AssocTile(entry.key, entry.value)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                assocTitle(entry.key),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                OpenWith.describe(entry.value),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        TextButton(onClick = { vm.clearDefault(entry.key) }) { Text("Clear") }
                    }
                }.forEach { entry ->
                    WithDivider(start = 16.dp) {
Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (entry.key == "(none)") "Files without extension"
                                else if (entry.key.startsWith("*")) OpenWith.categoryLabel(entry.key)
                                else ".${entry.key}",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                OpenWith.describe(entry.value),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { vm.clearDefault(entry.key) }) { Text("Clear") }
                    }
}
                }
                OutlinedButton(
                    onClick = {
                        vm.ask(
                            "Clear all default apps?",
                            "You will be asked which app to use again for every file type.",
                            "Clear all"
                        ) { vm.clearAllDefaults() }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) { Text("Clear all") }
            }

            SectionTitle("Trash")
            SwitchRow(
                "Enable trash",
                if (s.trashEnabled) "Deleted files go to trash so you can restore them"
                else "Deleted files are removed permanently",
                s.trashEnabled
            ) { v ->
                if (v) {
                    vm.updateSettings { it.copy(trashEnabled = true) }
                    vm.showMessage("Trash turned on. Deleted files can be restored")
                } else {
                    vm.ask(
                        "Turn off trash?",
                        "Deleted files will be removed permanently. You can still undo for a few seconds.",
                        "Turn off"
                    ) {
                        vm.updateSettings { it.copy(trashEnabled = false) }
                        vm.showMessage("Trash turned off. Deletes are permanent (Undo works for a few seconds)")
                    }
                }
            }
            LabelText("Empty trash automatically")
            val dayOptions = listOf(0, 7, 30, 60)
            ChipRow(
                listOf("Never", "After 7 days", "After 30 days", "After 60 days"),
                dayOptions.indexOf(s.trashAutoEmptyDays).coerceAtLeast(0),
                enabled = s.trashEnabled
            ) { i ->
                val days = dayOptions[i]
                val current = if (s.trashAutoEmptyDays == 0) Int.MAX_VALUE else s.trashAutoEmptyDays
                if (days > 0 && days < current) {
                    vm.ask(
                        "Empty trash after $days days?",
                        "Items in the trash that are older than $days days will be deleted automatically.",
                        "Use $days days"
                    ) { vm.updateSettings { it.copy(trashAutoEmptyDays = days) } }
                } else {
                    vm.updateSettings { it.copy(trashAutoEmptyDays = days) }
                }
            }
            OutlinedButton(
                onClick = { vm.openTrash() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("Open trash") }

            SectionTitle("File operations")
            LabelText("If a file already exists")
            ChipRow(listOf("Keep both", "Replace", "Skip"), s.conflictMode) { i ->
                vm.updateSettings { it.copy(conflictMode = i) }
            }

            SectionTitle("Maintenance")
            OutlinedButton(
                onClick = {
                    vm.ask(
                        "Clear thumbnail cache?",
                        "Thumbnails will be rebuilt as you browse, so folders may load a little slower at first. Your files are not touched.",
                        "Clear"
                    ) { vm.clearThumbCache() }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) { Text("Clear thumbnail cache") }
            OutlinedButton(
                onClick = {
                    vm.ask(
                        "Reset all settings?",
                        "Every option goes back to its default. Your files are not touched.",
                        "Reset"
                    ) { vm.resetSettings() }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) { Text("Reset all settings") }

            SectionTitle("About")
            Text(
                "VersaFiles 1.8",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, bottom = 32.dp)
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
