package com.versa.files

import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.shape.RoundedCornerShape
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

private class SettingEntry(
    val section: String,
    val search: String,
    val bare: Boolean = false,
    val content: @Composable () -> Unit
)

/** One rounded, tinted card holding a run of settings, separated by inset dividers. */
@Composable
private fun SettingsCard(entries: List<SettingEntry>) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        entries.forEachIndexed { i, e ->
            Column(Modifier.padding(vertical = 6.dp)) { e.content() }
            if (i < entries.lastIndex) RowDivider(16.dp)
        }
    }
}

@Composable
private fun SettingsSearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search settings") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        },
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
private fun ThemeGallery(vm: FileManagerViewModel, s: Settings) {
    LabelText("Themes")
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ThemePresets.forEach { t ->
            ThemeCard(t, t.matches(s)) {
                vm.updateSettings {
                    it.copy(themeMode = t.mode, palette = t.palette, amoled = t.amoled, corners = t.corners)
                }
            }
        }
    }
    Text(
        "Pick a ready-made look, or fine-tune the mode, color and corners below.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp)
    )
}

/** A small preview of how a theme looks, drawn from that theme's own colors. */
@Composable
private fun ThemeCard(t: ThemePreset, selected: Boolean, onClick: () -> Unit) {
    val dark = t.mode == ThemeMode.DARK
    val cs = remember(t) { schemeFromSeed(Palettes[t.palette].seed, dark) }
    val bg = if (dark && t.amoled) Color.Black else cs.surface
    val radius = when (t.corners) {
        0 -> 6.dp
        2 -> 22.dp
        else -> 14.dp
    }
    val shape = RoundedCornerShape(radius)
    Column(
        Modifier
            .width(104.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(116.dp)
                .clip(shape)
                .background(bg)
                .border(
                    if (selected) 3.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape
                )
                .padding(10.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(cs.primary)
                )
                repeat(3) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (i == 0) cs.primary else cs.primaryContainer)
                        )
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier
                                .weight(1f)
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(cs.onSurface.copy(alpha = 0.25f))
                        )
                    }
                }
            }
            if (selected) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = cs.primary,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(18.dp)
                )
            }
        }
        Text(
            t.name,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
        )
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
                .verticalScroll(vm.settingsScroll)
        ) {
            var query by remember { mutableStateOf("") }
            val entries = listOf(
                SettingEntry(
                    "Appearance",
                    "themes presets ready made look daylight midnight forest sunset blossom graphite violet deep sea dark light",
                    bare = true
                ) { ThemeGallery(vm, s) },
                SettingEntry("Appearance", "Theme") {
            LabelText("Theme")
            ChipRow(ThemeMode.entries.map { it.label }, s.themeMode.ordinal) { i ->
                vm.updateSettings { it.copy(themeMode = ThemeMode.entries[i]) }
            }
                },
                SettingEntry("Appearance", "AMOLED black Pure black background in dark theme") {
            SwitchRow("AMOLED black", "Pure black background in dark theme", s.amoled) { v ->
                vm.updateSettings { it.copy(amoled = v) }
            }
                },
                SettingEntry("Appearance", "Color Material You (follows your wallpaper) Custom color  Custom hue") {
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
                },
                SettingEntry("Appearance", "Corner style Sharp Rounded Extra round") {
            LabelText("Corner style")
            ChipRow(listOf("Sharp", "Rounded", "Extra round"), s.corners) { i ->
                vm.updateSettings { it.copy(corners = i) }
            }
                },
                SettingEntry("File list", "Folder view List Grid") {
            LabelText("Folder view")
            ChipRow(listOf("List", "Grid"), vm.viewMode.ordinal) { i ->
                vm.changeViewMode(ViewMode.entries[i])
            }
                },
                SettingEntry("File list", "Category view (Images, Videos, Audio, ...) List Grid") {
            LabelText("Category view for all (Images, Videos, Audio, ...)")
            ChipRow(listOf("List", "Grid"), vm.catViewModeAll?.ordinal ?: -1) { i ->
                vm.changeAllCatViewMode(ViewMode.entries[i])
            }
                },
                SettingEntry("File list", "Sort by") {
            LabelText("Default sort (any folder can have its own)")
            ChipRow(SortBy.entries.map { it.label.replaceFirstChar { c -> c.uppercase() } }, vm.sortBy.ordinal) { i ->
                vm.setSortOrder(SortBy.entries[i], vm.ascending)
            }
                },
                SettingEntry("File list", "Ascending order") {
            SwitchRow("Ascending order", null, vm.ascending) { v ->
                vm.setSortOrder(vm.sortBy, v)
            }
                },
                SettingEntry("File list", "Broken extensions Fix names like file.zip (1) Ask Automatic Ignore") {
            LabelText("Broken extensions, like file.zip (1)")
            ChipRow(listOf("Ask", "Fix automatically", "Ignore"), s.extFix) { i ->
                vm.updateSettings(refreshList = true) { it.copy(extFix = i) }
            }
                },
                SettingEntry("File list", "Search exclude exclusion options Folders Files and folders") {
            LabelText("Search \u201cExclude\u201d offers")
            ChipRow(listOf("Folders", "Files", "Files and folders"), s.excludeType) { i ->
                vm.updateSettings { it.copy(excludeType = i) }
            }
                },
                SettingEntry("File list", "Folders first") {
            SwitchRow("Folders first", null, s.foldersFirst) { v ->
                vm.updateSettings(refreshList = true) { it.copy(foldersFirst = v) }
            }
                },
                SettingEntry("File list", "Show hidden files Files and folders starting with a dot") {
            SwitchRow("Show hidden files", "Files and folders starting with a dot", vm.showHidden) {
                vm.toggleHidden()
            }
                },
                SettingEntry("File list", "Row density Compact Comfortable Spacious") {
            LabelText("Row density")
            ChipRow(listOf("Compact", "Comfortable", "Spacious"), s.density) { i ->
                vm.updateSettings { it.copy(density = i) }
            }
                },
                SettingEntry("File list", "Thumbnail size Small Medium Large") {
            LabelText("Thumbnail size")
            ChipRow(listOf("Small", "Medium", "Large"), s.thumbSize) { i ->
                vm.updateSettings { it.copy(thumbSize = i) }
            }
                },
                SettingEntry("File list", "Show thumbnails Turn off for the fastest scrolling") {
            SwitchRow("Show thumbnails", "Turn off for the fastest scrolling", s.showThumbs) { v ->
                vm.updateSettings { it.copy(showThumbs = v) }
            }
                },
                SettingEntry("File list", "Show thumbnails for Images Videos Audio cover art App icons (APK) PDF first page") {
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
                },
                SettingEntry("File list", "Show file sizes") {
            SwitchRow("Show file sizes", null, s.showSizes) { v ->
                vm.updateSettings { it.copy(showSizes = v) }
            }
                },
                SettingEntry("File list", "Show dates") {
            SwitchRow("Show dates", null, s.showDates) { v ->
                vm.updateSettings { it.copy(showDates = v) }
            }
                },
                SettingEntry("File list", "Date format") {
            LabelText("Date format")
            ChipRow(DateStyle.entries.map { it.label }, s.dateStyle.ordinal) { i ->
                vm.updateSettings { it.copy(dateStyle = DateStyle.entries[i]) }
            }
                },
                SettingEntry("File list", "Size units Binary (1024) Decimal (1000)") {
            LabelText("Size units")
            ChipRow(listOf("Binary (1024)", "Decimal (1000)"), if (s.binaryUnits) 0 else 1) { i ->
                vm.updateSettings { it.copy(binaryUnits = i == 0) }
            }
                },
                SettingEntry("Home screen", "Start in") {
            LabelText("Start in")
            ChipRow(StartLocation.entries.map { it.label }, s.startLocation.ordinal) { i ->
                vm.updateSettings { it.copy(startLocation = StartLocation.entries[i]) }
            }
                },
                SettingEntry("Home screen", "Recent files") {
            SwitchRow("Recent files", null, s.showRecent) { v ->
                vm.updateSettings { it.copy(showRecent = v) }
            }
                },
                SettingEntry("Home screen", "Categories") {
            SwitchRow("Categories", null, s.showCategories) { v ->
                vm.updateSettings { it.copy(showCategories = v) }
            }
                },
                SettingEntry("Home screen", "Quick access") {
            SwitchRow("Quick access", null, s.showQuickAccess) { v ->
                vm.updateSettings { it.copy(showQuickAccess = v) }
            }
                },
                SettingEntry("Behavior", "Ask before deleting When off, deleted items go straight to trash") {
            SwitchRow(
                "Ask before deleting",
                "When off, deleted items go straight to trash",
                s.confirmDelete
            ) { v -> vm.updateSettings { it.copy(confirmDelete = v) } }
                },
                SettingEntry("Behavior", "Confirm important actions Ask before clean-ups, restores, resets, replacing files and stopping operations") {
            SwitchRow(
                "Confirm important actions",
                "Ask before clean-ups, restores, resets, replacing files and stopping operations",
                s.confirmDangerous
            ) { v -> vm.updateSettings { it.copy(confirmDangerous = v) } }
                },
                SettingEntry("Behavior", "Text editor font size:  sp") {
            LabelText("Text editor font size: ${s.editorFontSize} sp")
            Slider(
                value = s.editorFontSize.toFloat(),
                onValueChange = { v -> vm.updateSettings { it.copy(editorFontSize = v.roundToInt()) } },
                valueRange = 11f..22f,
                steps = 10,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
                },
                SettingEntry("Opening files", "Ask which app to use Show the Open with list (JUST ONCE / ALWAYS) when you tap a file VersaFiles will ask which app to use Files open with your saved or first choice") {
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
                },
                SettingEntry("Opening files", "Built-in text editor opens files up to 100 KB 200 KB 500 KB 1 MB Bigger files, binary files and files with giant lines open in a safe read-only viewer.") {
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
                },
                SettingEntry("Opening files", "File associations (choose an app per file type)") {
            OutlinedButton(
                onClick = { vm.openAssociations() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("File associations (choose an app per file type)") }
                },
                SettingEntry("Opening files", "Always-open choices None yet. Choose ALWAYS in the Open with list to set one. Clear Clear all default apps? You will be asked which app to use again for every file type. Clear all Clear all", bare = true) {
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
                },
                SettingEntry("Trash", "Enable trash Deleted files go to trash so you can restore them Deleted files are removed permanently Trash turned on. Deleted files can be restored Turn off trash? Deleted files will be removed permanently. You can still undo for a few seconds. Turn off Trash turned off. Deletes are permanent (Undo works for a few seconds)") {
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
                },
                SettingEntry("Trash", "Empty trash automatically Never After 7 days After 30 days After 60 days Empty trash after  days? Items in the trash that are older than  days will be deleted automatically. Use  days") {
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
                },
                SettingEntry("Trash", "Open trash") {
            OutlinedButton(
                onClick = { vm.openTrash() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("Open trash") }
                },
                SettingEntry("File operations", "If a file already exists Keep both Replace Skip") {
            LabelText("If a file already exists")
            ChipRow(listOf("Keep both", "Replace", "Skip"), s.conflictMode) { i ->
                vm.updateSettings { it.copy(conflictMode = i) }
            }
                },
                SettingEntry("Maintenance", "Clear thumbnail cache? Thumbnails will be rebuilt as you browse, so folders may load a little slower at first. Your files are not touched. Clear Clear thumbnail cache") {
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
                },
                SettingEntry("Background", "Keep running in background battery optimization unrestricted playback downloads Wi-Fi share dontkillmyapp") {
            val bgContext = androidx.compose.ui.platform.LocalContext.current
            fun ignoringNow(): Boolean = try {
                (bgContext.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
                    .isIgnoringBatteryOptimizations(bgContext.packageName)
            } catch (e: Exception) {
                false
            }
            var ignoring by remember { mutableStateOf(ignoringNow()) }
            // The system dialog is a separate screen, so check again when we come back
            androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                ignoring = ignoringNow()
            }
            GroupedRow(true, true, {
                if (ignoring) {
                    try {
                        bgContext.startActivity(
                            android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        )
                    } catch (e: Exception) {
                        vm.showMessage("Could not open the battery settings")
                    }
                } else {
                    try {
                        bgContext.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                android.net.Uri.parse("package:" + bgContext.packageName)
                            )
                        )
                    } catch (e: Exception) {
                        try {
                            bgContext.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                            )
                        } catch (e2: Exception) {
                            vm.showMessage("Could not open the battery settings")
                        }
                    }
                }
            }, 72.dp) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Keep running in background",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        if (ignoring) "On" else "Off. Tap to allow.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                "If your phone still stops the app, also set its battery to Unrestricted in system settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
            )
            TextButton(
                onClick = {
                    try {
                        bgContext.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://dontkillmyapp.com")
                            )
                        )
                    } catch (e: Exception) {
                        vm.showMessage("Could not open the link")
                    }
                },
                modifier = Modifier.padding(start = 8.dp)
            ) { Text("dontkillmyapp.com") }
                },
                SettingEntry("Backup & restore", "Backup & restore export import save copy settings favorites automatic backup") {
            val backupCtx = androidx.compose.ui.platform.LocalContext.current
            val backupPrefs = remember { Prefs(backupCtx) }
            OutlinedButton(
                onClick = { vm.openBackup() },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("Backup & restore") }
            Text(
                Backup.lastText(backupPrefs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
            )
                },
                SettingEntry("Maintenance", "Reset all settings? Every option goes back to its default. Your files are not touched. Reset Reset all settings") {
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
                },
                SettingEntry("About", "VersaFiles 1.8") {
            Text(
                "VersaFiles 1.8",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, bottom = 32.dp)
            )
                }
            )
            SettingsSearchField(query) { query = it }
            val tokens = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
            val shown = entries.filter { e ->
                val hay = (e.section + " " + e.search).lowercase()
                tokens.all { it in hay }
            }
            if (shown.isEmpty()) {
                Text(
                    "No settings match \u201c${query.trim()}\u201d",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
            shown.groupBy { it.section }.forEach { (section, list) ->
                SectionTitle(section)
                val blocks = ArrayList<List<SettingEntry>>()
                var acc = ArrayList<SettingEntry>()
                for (e in list) {
                    if (e.bare) {
                        if (acc.isNotEmpty()) {
                            blocks.add(acc)
                            acc = ArrayList()
                        }
                        blocks.add(listOf(e))
                    } else {
                        acc.add(e)
                    }
                }
                if (acc.isNotEmpty()) blocks.add(acc)
                blocks.forEach { block ->
                    if (block[0].bare) block[0].content() else SettingsCard(block)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
