package top.zainzh.rearscreen

import android.os.Bundle
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.*
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable internal fun rememberVirtualRearCastMode(): Boolean {
    val context = LocalContext.current
    val preferences = remember(context) { RearCastMode.preferences(context) }
    var virtual by remember(context) { mutableStateOf(RearCastMode.useVirtual(context)) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == RearCastMode.VIRTUAL) virtual = RearCastMode.useVirtual(context)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return virtual
}

@Composable internal fun RearCastModeToggle(virtual: Boolean) {
    val context = LocalContext.current
    AppToggle(stringResource(R.string.rear_cast_mode_title),
        stringResource(if (virtual) R.string.rear_cast_mode_on else R.string.rear_cast_mode_off) + "\n" +
                stringResource(R.string.rear_cast_mode_next), virtual,
        modifier = Modifier.testTag("rear_cast_mode_toggle"),
        onChange = { RearCastMode.setVirtual(context, it) })
}

/** Java controllers publish plain modal state; only this renderer creates UI. */
class MiuixDialogUi(private val activity: ComponentActivity) {
    private data class Model(val title: String, val message: String, val labels: List<String>, val actions: List<Runnable?>,
        val number: Boolean = false, val min: Int = 1, val max: Int = Int.MAX_VALUE, val save: java.util.function.IntConsumer? = null, val pinned: Int = 0, val selectedChoice: Int? = null)
    private var model by mutableStateOf<Model?>(null)
    private data class Guide(
        val title: String, val reason: String, val labels: List<String>, val actions: List<Runnable?>,
        val selected: Int? = null, val switchState: Boolean? = null,
    )
    private var guide by mutableStateOf<Guide?>(null)
    private var guideShowing by mutableStateOf(false)
    private var showing by mutableStateOf(false)
    private var generation = 0L
    private var draft by mutableStateOf("")
    private var error by mutableStateOf(false)
    private var kind: String? = null
    val view: View = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent { AppTheme { Render() } }
    }
    fun show(title: String, message: String, labels: Array<String>, actions: Array<Runnable?>) {
        guideShowing = false; kind = null; generation++; model = Model(title, message, labels.toList(), actions.toList()); showing = true
    }
    fun showChoice(title: String, message: String, labels: Array<String>, actions: Array<Runnable?>, selected: Int) {
        guideShowing = false
        kind = null
        generation++
        model = Model(title, message, labels.toList(), actions.toList(), selectedChoice = selected)
        showing = true
    }
    fun showWithPinnedActions(title: String, message: String, labels: Array<String>, actions: Array<Runnable?>) {
        guideShowing = false; kind = null; generation++; model = Model(title, message, labels.toList(), actions.toList(), pinned = minOf(2, labels.size)); showing = true
    }
    fun number(kind: String, title: String, help: String, value: Int, min: Int, max: Int, save: java.util.function.IntConsumer, reset: Runnable?) {
        guideShowing = false; this.kind = kind; draft = value.toString(); error = false
        val labels = mutableListOf(NativeStrings.get(activity, "apply"), NativeStrings.get(activity, "cancel"))
        val actions = mutableListOf<Runnable?>(null, null)
        if (reset != null) { labels += NativeStrings.get(activity, "reset_dpi"); actions += reset }
        generation++; model = Model(title, help, labels, actions, true, min, max, save); showing = true
    }
    fun showGuide(title: String, reason: String, label: String, action: Runnable) =
        publishGuide(Guide(title, reason, listOf(label), listOf(action)))

    fun showGuideToggle(title: String, reason: String, label: String, checked: Boolean, action: Runnable) =
        publishGuide(Guide(title, reason, listOf(label), listOf(action), switchState = checked))

    fun showGuideChoices(title: String, reason: String, labels: Array<String>, actions: Array<Runnable?>, selected: Int) =
        publishGuide(Guide(title, reason, labels.toList(), actions.toList(), selected = selected))

    private fun publishGuide(next: Guide) {
        showing = false
        kind = null
        generation++
        guide = next
        guideShowing = true
    }

    fun restoreDraft(value: String) { draft = value }
    fun saveState(bundle: Bundle) {
        if (showing && model?.number == true) { bundle.putString("native_number_kind", kind); bundle.putString("native_number_draft", draft) }
    }
    fun isShowing(title: String): Boolean = (showing && model?.title == title) || (guideShowing && guide?.title == title)
    fun isVisible(): Boolean = showing || guideShowing
    fun dismiss() { showing = false; guideShowing = false }

    private fun invoke(current: Model, index: Int, sessionGeneration: Long) {
        if (!showing || generation != sessionGeneration) return
        if (current.number && index == 0) {
            val value = draft.trim().toIntOrNull()
            if (value == null || value !in current.min..current.max) error = true
            else { dismiss(); current.save?.accept(value) }
        } else { dismiss(); current.actions[index]?.run() }
    }

    @Composable private fun DialogAction(current: Model, index: Int, sessionGeneration: Long) {
        key(sessionGeneration, index) {
            TextButton(current.labels[index], { invoke(current, index, sessionGeneration) },
                Modifier.fillMaxWidth().testTag("modal_action_$index").then(
                if (current.selectedChoice != null && current.actions[index] != null)
                    Modifier.semantics { selected = current.selectedChoice == index } else Modifier
            ), minHeight = 48.dp,
                enabled = showing && generation == sessionGeneration,
                cornerRadius = 16.dp, colors = when {
                    current.number && index >= 2 -> ButtonDefaults.textButtonColors().copy(
                        color = Color.Transparent, textColor = AppPalette.accent())
                    index == (current.selectedChoice ?: 0) -> ButtonDefaults.textButtonColorsPrimary()
                    else -> ButtonDefaults.textButtonColors()
                })
        }
    }
    @Composable private fun DialogBody(current: Model, sessionGeneration: Long, firstInBody: Int) {
        SelectionContainer { Text(current.message, fontSize = 14.sp, color = AppPalette.secondary(), modifier = Modifier.testTag("modal_message")) }
        if (current.number) {
            TextField(value = draft, onValueChange = {
                if (showing && generation == sessionGeneration) { draft = it; error = false }
            }, label = current.title,
                textStyle = MiuixTheme.textStyles.main.copy(color = AppPalette.text()),
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().testTag("number_input").semantics {
                    if (error) error(activity.getString(R.string.ui_number_range_error, current.min, current.max))
                },
                enabled = showing)
            if (error) Text(activity.getString(R.string.ui_number_range_error, current.min, current.max), color = AppPalette.destructive(),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        for (index in firstInBody until current.labels.size) DialogAction(current, index, sessionGeneration)
    }
    @Composable private fun Render() {
        val guidance = guide
        SettingGuideSheet(guideShowing, guidance?.title.orEmpty(), guidance?.reason.orEmpty(),
            onDismiss = { if (guide === guidance) dismiss() }) {
            if (guidance != null) key(guidance) {
                fun run(index: Int) {
                    if (!guideShowing || guide !== guidance) return
                    dismiss()
                    guidance.actions[index]?.run()
                }
                when {
                    guidance.switchState != null -> {
                        SettingGuideToggle(guidance.labels[0], guidance.switchState, Modifier.testTag("modal_action_0")) {
                            if (it != guidance.switchState) run(0)
                        }
                        TextButton(NativeStrings.get(activity, "cancel"), { dismiss() },
                            Modifier.fillMaxWidth().testTag("modal_action_1"), minHeight = 48.dp)
                    }
                    guidance.selected != null -> {
                        Column(Modifier.fillMaxWidth().selectableGroup()) {
                            guidance.labels.forEachIndexed { index, label ->
                                if (index > 0) AppDivider()
                                val selected = guidance.selected == index
                                val active = guidance.actions[index] != null
                                AppRow(label, null, Modifier.testTag("modal_action_$index").selectable(selected,
                                    enabled = active, role = Role.RadioButton, onClick = { run(index) }),
                                    enabled = active, trailing = {
                                        RadioButton(selected, onClick = null, modifier = Modifier.clearAndSetSemantics { })
                                    })
                            }
                        }
                    }
                    else -> SettingGuideDecision(guidance.labels[0], { run(0) }, ::dismiss)
                }
            }
        }
        val current = model
        val renderGeneration = generation
        val focusManager = LocalFocusManager.current
        LaunchedEffect(showing) { if (!showing) focusManager.clearFocus(force = true) }
        WindowDialog(show = showing, title = current?.title,
            modifier = Modifier.inactiveInteractionIsolation(!showing),
            onDismissRequest = { if (showing && generation == renderGeneration) dismiss() },
            onDismissFinished = {
                if (!showing && generation == renderGeneration) { model = null; kind = null }
            }) {
            if (current != null) {
                val maximum = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .65f }
                val footer = when {
                    current.pinned > 0 -> current.pinned
                    current.number -> minOf(2, current.labels.size)
                    current.selectedChoice == null && current.labels.size <= 2 -> current.labels.size
                    else -> 0
                }
                if (footer == 0) {
                    Column(Modifier.fillMaxWidth().heightIn(max = maximum).inactiveInteractionIsolation(!showing).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) { DialogBody(current, renderGeneration, 0) }
                } else {
                    AppDialogDecisionContent(
                        modifier = Modifier.inactiveInteractionIsolation(!showing),
                        footer = {
                            if (footer == 2) key(renderGeneration) {
                                AppActionPair(current.labels[1], { invoke(current, 1, renderGeneration) },
                                    current.labels[0], { invoke(current, 0, renderGeneration) },
                                    secondaryModifier = Modifier.testTag("modal_action_1"), primaryModifier = Modifier.testTag("modal_action_0"),
                                    secondaryEnabled = showing, primaryEnabled = showing)
                            } else DialogAction(current, 0, renderGeneration)
                        },
                    ) { DialogBody(current, renderGeneration, footer) }
                }
            }
        }
    }
}

/** A stable Miuix window while transfer/verification state changes. */
class UpdateDialogUi(activity: ComponentActivity, private val cancel: Runnable) {
    private data class Model(val title: String, val current: String, val status: String, val details: String,
        val showReleaseNotes: Boolean, val notesScope: String,
        val notesAdded: List<String>, val notesImproved: List<String>, val notesFixed: List<String>,
        val notesAddedTitle: String, val notesImprovedTitle: String, val notesFixedTitle: String, val notesEmpty: String,
        val progress: Int, val indeterminate: Boolean, val labels: List<String>, val actions: List<Runnable>)
    private var model by mutableStateOf<Model?>(null)
    private var showing by mutableStateOf(false)
    private var generation = 0L
    val view: View = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            AppTheme {
                val current = model
                val renderGeneration = generation
                val focusManager = LocalFocusManager.current
                LaunchedEffect(showing) { if (!showing) focusManager.clearFocus(force = true) }
                WindowDialog(show = showing, title = current?.title,
                    modifier = Modifier.inactiveInteractionIsolation(!showing),
                    onDismissRequest = { if (showing && generation == renderGeneration) cancel.run() },
                    onDismissFinished = { if (!showing && generation == renderGeneration) model = null }) {
                    if (current != null) Column(Modifier.fillMaxWidth().heightIn(max = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * .74f })
                        .inactiveInteractionIsolation(!showing), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        fun runAction(index: Int) {
                            if (showing && generation == renderGeneration) current.actions[index].run()
                        }
                        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(current.current, fontSize = 14.sp, color = AppPalette.secondary(), modifier = Modifier.testTag("update_dialog_current"))
                            if (current.status.isNotEmpty()) Text(current.status, color = AppPalette.text(), modifier = Modifier.testTag("update_dialog_status").semantics { liveRegion = LiveRegionMode.Polite })
                            if (current.progress >= 0) LinearProgressIndicator(progress = if (current.indeterminate) null else current.progress / 100f, modifier = Modifier.fillMaxWidth())
                            // Keep the initial APK size and release-page link together so more notes fit in short windows.
                            if (current.showReleaseNotes && current.status.isEmpty() && current.labels.size == 3) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(current.details, fontSize = 14.sp, color = AppPalette.secondary(),
                                        modifier = Modifier.weight(1f))
                                    UpdateReleaseLink(current, 1, renderGeneration, Modifier.weight(1f), { runAction(1) })
                                }
                            } else {
                                Text(current.details, fontSize = 14.sp, color = AppPalette.secondary())
                                for (index in 1 until current.labels.lastIndex) {
                                    UpdateReleaseLink(current, index, renderGeneration, Modifier.fillMaxWidth(), { runAction(index) })
                                }
                            }
                            if (current.showReleaseNotes) {
                                if (current.notesScope.isNotEmpty()) {
                                    Text(current.notesScope, fontSize = 14.sp, color = AppPalette.secondary(),
                                        modifier = Modifier.testTag("update_release_notes_scope"))
                                }
                                val hasNotes = current.notesAdded.isNotEmpty() || current.notesImproved.isNotEmpty() || current.notesFixed.isNotEmpty()
                                if (hasNotes) {
                                    ReleaseNoteGroup(current.notesAddedTitle, current.notesAdded)
                                    ReleaseNoteGroup(current.notesImprovedTitle, current.notesImproved)
                                    ReleaseNoteGroup(current.notesFixedTitle, current.notesFixed)
                                } else {
                                    Text(current.notesEmpty, fontSize = 14.sp, color = AppPalette.secondary(),
                                        modifier = Modifier.testTag("update_release_notes_empty"))
                                }
                            }
                        }
                        if (current.labels.size >= 2) key(renderGeneration) {
                            val last = current.labels.lastIndex
                            AppActionPair(current.labels[last], { runAction(last) }, current.labels[0], { runAction(0) },
                                secondaryModifier = Modifier.testTag("update_dialog_action_$last"),
                                primaryModifier = Modifier.testTag("update_dialog_action_0"),
                                secondaryEnabled = showing, primaryEnabled = showing)
                        } else if (current.labels.size == 1) key(renderGeneration) {
                            TextButton(current.labels[0], { runAction(0) },
                                Modifier.fillMaxWidth().testTag("update_dialog_action_0"), minHeight = 48.dp,
                                cornerRadius = 16.dp, enabled = showing)
                        }
                    }
                }
            }
        }
    }
    @Composable
    private fun UpdateReleaseLink(current: Model, index: Int, renderGeneration: Long, modifier: Modifier, onClick: () -> Unit) {
        key(renderGeneration, index) {
            TextButton(current.labels[index], onClick, modifier.testTag("update_dialog_action_$index"),
                minHeight = 48.dp, cornerRadius = 16.dp, insideMargin = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                enabled = showing, colors = ButtonDefaults.textButtonColors().copy(
                    color = Color.Transparent, textColor = AppPalette.accent()))
        }
    }

    fun update(title: String, current: String, status: String, details: String, showReleaseNotes: Boolean,
        progress: Int, indeterminate: Boolean,
        notesAdded: Array<String>, notesImproved: Array<String>, notesFixed: Array<String>,
        notesAddedTitle: String, notesImprovedTitle: String, notesFixedTitle: String, notesEmpty: String,
        labels: Array<String>, actions: Array<Runnable>, notesScope: String = "") {
        if (!showing) generation++
        model = Model(title, current, status, details, showReleaseNotes, notesScope, notesAdded.toList(), notesImproved.toList(), notesFixed.toList(),
            notesAddedTitle, notesImprovedTitle, notesFixedTitle, notesEmpty, progress, indeterminate,
            labels.toList(), actions.toList())
        showing = true
    }
    fun dismiss() { showing = false }
}

@Composable
private fun ReleaseNoteGroup(title: String, items: List<String>) {
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 14.sp, color = AppPalette.text(), fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() })
        items.forEach { item ->
            val strongColor = AppPalette.text()
            val annotatedItem = remember(item, strongColor) {
                parseReleaseNoteMarkdown(item, strongColor = strongColor)
            }
            Row(
                modifier = Modifier.fillMaxWidth()
                    .semantics(mergeDescendants = true) { }
                    .testTag("update_release_note_item"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text("•", fontSize = 14.sp, color = AppPalette.secondary())
                Text(
                    text = annotatedItem,
                    fontSize = 14.sp,
                    color = AppPalette.secondary(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
