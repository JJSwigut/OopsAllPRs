package com.jjswigut.oopsallprs.ui.routine

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.platform.RoutineExchangeHandoff
import com.jjswigut.oopsallprs.platform.RoutinePasteButton
import com.jjswigut.oopsallprs.platform.requestLocalRoutine
import com.jjswigut.oopsallprs.domain.model.ReusableRoutine
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.component.FitCard
import com.jjswigut.oopsallprs.ds.component.FitDialog
import com.jjswigut.oopsallprs.ds.component.FitTextField
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationTextAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class RoutineExchangeAction { PLAN, PASTE }

@Composable
internal fun RoutineExchangeFlow(
    action: RoutineExchangeAction,
    catalog: RoutineExchangeCatalog,
    weightUnit: WeightUnit,
    training: RoutineTrainingContext,
    routines: List<ReusableRoutine>,
    handoff: RoutineExchangeHandoff?,
    localRoutineRelayToken: String?,
    onReviewInEditor: (TemplateImport) -> Unit,
    onDismiss: () -> Unit
) {
    var catalogEntries by remember { mutableStateOf<List<ExchangeExercise>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(catalog, action) {
        try {
            catalogEntries = catalog.available().filter { it.mode != null }.sortedBy { it.definition.displayName }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            loadError = "Couldn't load exercises. Close this window and try again."
        }
    }
    FitDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
            FoundationText(
                if (action == RoutineExchangeAction.PLAN) "Plan with my AI" else "Paste a template",
                style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
            )
            val entries = catalogEntries
            when {
                loadError != null -> FoundationMutedText(requireNotNull(loadError))
                entries == null -> FoundationMutedText("Loading exercises…")
                action == RoutineExchangeAction.PLAN -> PlanRoutinePrompt(
                    entries, weightUnit, training, routines, handoff,
                    relayToken = localRoutineRelayToken,
                    catalog = catalog,
                    onReviewInEditor = onReviewInEditor
                )
                else -> PasteRoutineProposal(
                    exercises = entries,
                    handoff = handoff,
                    onValidate = { text, replacements -> catalog.review(text, replacements) },
                    onReviewInEditor = onReviewInEditor,
                    onFileCancelled = onDismiss
                )
            }
            FitButton("Close", onDismiss, modifier = Modifier.fillMaxWidth(), style = FitButtonStyle.Secondary)
        }
    }
}

@Composable
private fun PlanRoutinePrompt(
    exercises: List<ExchangeExercise>,
    weightUnit: WeightUnit,
    training: RoutineTrainingContext,
    routines: List<ReusableRoutine>,
    handoff: RoutineExchangeHandoff?,
    relayToken: String?,
    catalog: RoutineExchangeCatalog,
    onReviewInEditor: (TemplateImport) -> Unit
) {
    val scope = rememberCoroutineScope()
    val variations = remember(routines, exercises, weightUnit) {
        val byId = exercises.associateBy { it.definition.id }
        routines.mapNotNull { it.toTemplateVariation(byId, weightUnit) }
    }
    var request by remember { mutableStateOf("") }
    var availableEquipment by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf(emptySet<FoundationId>()) }
    var period by remember { mutableStateOf<TrainingContextPeriod?>(null) }
    var variation by remember { mutableStateOf<TemplateVariation?>(null) }
    var choosingVariation by remember { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<Pair<String, String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val preview = prompt
    if (preview != null) {
        CopyablePrompt(preview.first, preview.second, handoff)
        if (relayToken != null) {
            LocalRoutineReview(preview.first, relayToken, catalog, onReviewInEditor)
        }
        FitButton("Edit prompt", { prompt = null }, style = FitButtonStyle.Secondary)
        return
    }
    FoundationMutedText("Copy a prompt to your AI chat. Saving its reply as a template requires Full Access.")
    FitTextField(
        value = request,
        onValueChange = { request = it.take(4_000) },
        placeholder = "What do you want to train?",
        singleLine = false,
        modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp)
    )
    if (exercises.isEmpty()) {
        FoundationMutedText("Add an eligible exercise to plan a template.")
        return
    }
    FitTextField(
        value = availableEquipment,
        onValueChange = { availableEquipment = it.take(240) },
        placeholder = "What equipment do you have? (optional)",
        modifier = Modifier.fillMaxWidth()
    )
    if (variations.isNotEmpty()) {
        FoundationTextAction(
            variation?.let { "Starting template: ${it.name}" } ?: "Make a variation",
            onClick = { choosingVariation = !choosingVariation }
        )
        if (choosingVariation) {
            variations.forEach { source ->
                FoundationTextAction(source.name, onClick = {
                    variation = source
                    selection = source.exerciseIds
                    choosingVariation = false
                })
            }
            if (variation != null) {
                FoundationTextAction("Remove starting template", onClick = {
                    variation = null
                    choosingVariation = false
                })
            }
        }
    }
    FoundationText("Choose exercises", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
    FoundationMutedText("Search by name or available equipment. ${selection.size} selected")
    ExchangeExerciseChoices(
        exercises = exercises,
        query = query,
        onQueryChange = { query = it },
        selection = selection,
        onChoose = { id ->
            selection = when {
                id in selection -> selection - id
                selection.size < MAX_TEMPLATE_EXERCISES -> selection + id
                else -> selection
            }
        }
    )
    TrainingPeriodChoices(period, { period = it }, optional = true)
    error?.let { FoundationMutedText(it) }
    FitButton(
        text = if (loading) "Preparing…" else "Preview prompt",
        onClick = {
            val requested = request
            val equipment = availableEquipment
            val selected = selection
            val selectedPeriod = period
            val selectedVariation = variation
            loading = true
            error = null
            scope.launch {
                try {
                    val recent = selectedPeriod?.let { training.read(it, weightUnit, selected) }
                    val active = exercises.filter { it.definition.id in selected }
                    val context = listOfNotNull(selectedVariation?.text, recent?.text).joinToString("\n\n")
                    val text = buildRoutinePrompt(requested, active, weightUnit, context, availableEquipment = equipment)
                    val summary = listOfNotNull("${selected.size} exercises", recent?.summary).joinToString(" • ")
                    if (text.length > MAX_PROMPT_LENGTH) {
                        error = "This prompt has ${text.length} characters. Choose fewer exercises or a shorter training period."
                    } else {
                        prompt = text to summary
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Exception) {
                    error = "Couldn't prepare the prompt. Try again."
                } finally {
                    loading = false
                }
            }
        },
        enabled = request.isNotBlank() && selection.isNotEmpty() && !loading,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun LocalRoutineReview(
    prompt: String,
    relayToken: String,
    catalog: RoutineExchangeCatalog,
    onReviewInEditor: (TemplateImport) -> Unit
) {
    val scope = rememberCoroutineScope()
    var loading by remember(prompt) { mutableStateOf(false) }
    var result by remember(prompt) { mutableStateOf<TemplateReview?>(null) }
    val live = relayToken != "1"
    if (live) FoundationMutedText("Sends this preview to OpenAI through the local relay. Use synthetic data.")
    FitButton(
        when {
            loading -> "Generating template…"
            live -> "Generate with OpenAI"
            else -> "Generate simulated template"
        },
        onClick = {
            if (!loading) {
                loading = true
                result = null
                scope.launch {
                    try {
                        result = when (val reply = requestLocalRoutine(prompt, relayToken, MAX_TEMPLATE_TEXT * 4)) {
                            is FoundationResult.Success -> catalog.review(reply.value, emptyMap())
                            is FoundationResult.Failure -> TemplateReview.Invalid(reply.error.message)
                        }
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        result = TemplateReview.Invalid("Couldn't check the generated template. Try again.")
                    } finally {
                        loading = false
                    }
                }
            }
        },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
        style = FitButtonStyle.Secondary
    )
    when (val review = result) {
        is TemplateReview.Ready -> RoutineImportReview(review.value, onReviewInEditor)
        is TemplateReview.Invalid -> FoundationMutedText(review.message)
        is TemplateReview.MissingExercise -> FoundationMutedText("Exercise ${review.index + 1} is unavailable. Edit the prompt to choose another exercise.")
        null -> Unit
    }
}

@Composable
private fun TrainingPeriodChoices(
    selected: TrainingContextPeriod?,
    onSelect: (TrainingContextPeriod?) -> Unit,
    optional: Boolean
) {
    FoundationText(if (optional) "Include training history" else "Training period", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
    val options = listOfNotNull(
        if (optional) "None" to null else null,
        "7 days" to TrainingContextPeriod.WEEK,
        "28 days" to TrainingContextPeriod.FOUR_WEEKS
    )
    Row(horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
        options.forEach { (label, period) ->
            val style = if (period == selected) FitButtonStyle.Primary else FitButtonStyle.Secondary
            FitButton(label, { onSelect(period) }, style = style, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ProgressPromptDialog(
    training: RoutineTrainingContext,
    weightUnit: WeightUnit,
    handoff: RoutineExchangeHandoff?,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var exerciseChoices by remember { mutableStateOf(emptyMap<FoundationId, String>()) }
    var chosenExercises by remember { mutableStateOf(emptySet<FoundationId>()) }
    var showExerciseFilter by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    LaunchedEffect(training, showExerciseFilter) {
        if (showExerciseFilter) {
            try {
                exerciseChoices = training.exerciseChoices()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // The unfiltered preview remains available if exercise choices cannot load.
            }
        }
    }
    var question by remember { mutableStateOf("") }
    var period by remember { mutableStateOf(TrainingContextPeriod.WEEK) }
    var prompt by remember { mutableStateOf<Pair<String, String>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    FitDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding().heightIn(max = 640.dp).verticalScroll(rememberScrollState())
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
            FoundationText("Ask my AI about my progress", style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface))
            val preview = prompt
            if (preview != null) {
                CopyablePrompt(preview.first, preview.second, handoff)
                FitButton("Edit prompt", { prompt = null }, style = FitButtonStyle.Secondary)
            } else {
                FitTextField(
                    question, { question = it.take(4_000) },
                    placeholder = "What would you like to understand?",
                    modifier = Modifier.fillMaxWidth().heightIn(max = 120.dp), singleLine = false
                )
                TrainingPeriodChoices(period, { period = requireNotNull(it) }, optional = false)
                FoundationTextAction(
                    if (chosenExercises.isEmpty()) "Filter exercises" else "${chosenExercises.size} exercises selected",
                    onClick = { showExerciseFilter = !showExerciseFilter }
                )
                if (showExerciseFilter) {
                    FitTextField(filterQuery, { filterQuery = it }, placeholder = "Search logged exercises")
                    val matching = exerciseChoices.filterValues { it.contains(filterQuery.trim(), ignoreCase = true) }
                    matching.entries.take(5).forEach { (id, name) ->
                        val selected = id in chosenExercises
                        FoundationText(
                            if (selected) "✓ $name" else name,
                            modifier = Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) {
                                chosenExercises = if (selected) chosenExercises - id else chosenExercises + id
                            }.padding(vertical = FitTheme.spacing.sm)
                        )
                    }
                    if (matching.size > 5) FoundationMutedText("Search to see more matches")
                    if (chosenExercises.isNotEmpty()) {
                        FoundationTextAction("Clear exercise filter", onClick = { chosenExercises = emptySet() })
                    }
                }
                error?.let { FoundationMutedText(it) }
                FitButton(
                    if (loading) "Preparing…" else "Preview prompt",
                    onClick = {
                        val asked = question.trim()
                        val selected = period
                        val exerciseIds = chosenExercises.takeIf { it.isNotEmpty() }
                        loading = true
                        error = null
                        scope.launch {
                            try {
                                val context = training.read(selected, weightUnit, exerciseIds)
                                val text = "$asked\n\n${context.text}\n\nCite the set references in your answer and identify lifts with too little evidence."
                                when {
                                    context.setCount == 0 -> error = "There are no confirmed sets in this period. Try a longer period or log a workout."
                                    text.length > MAX_PROMPT_LENGTH -> error = "This prompt has ${text.length} characters. Choose fewer exercises or a shorter period."
                                    else -> prompt = text to context.summary
                                }
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (_: Exception) {
                                error = "Couldn't prepare the prompt. Try again."
                            } finally {
                                loading = false
                            }
                        }
                    },
                    enabled = question.isNotBlank() && !loading,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            FitButton("Close", onDismiss, style = FitButtonStyle.Secondary, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CopyablePrompt(prompt: String, summary: String, handoff: RoutineExchangeHandoff?) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(prompt) { mutableStateOf(false) }
    var shareError by remember(prompt) { mutableStateOf<String?>(null) }
    FoundationMutedText("$summary • ${prompt.length} characters")
    FitCard(glow = FitTheme.glow.none) {
        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            SelectionContainer { FoundationText(prompt) }
        }
    }
    FitButton(
        text = if (copied) "Copied" else "Copy prompt",
        onClick = {
            if (handoff == null) clipboard.setText(AnnotatedString(prompt)) else handoff.copyPrompt(prompt)
            copied = true
        },
        modifier = Modifier.fillMaxWidth()
    )
    if (handoff != null) {
        FitButton(
            "Share prompt",
            onClick = {
                shareError = (handoff.sharePrompt(prompt) as? FoundationResult.Failure)?.error?.message
            },
            modifier = Modifier.fillMaxWidth(),
            style = FitButtonStyle.Secondary
        )
    }
    shareError?.let { FoundationMutedText(it) }

}

@Composable
private fun PasteRoutineProposal(
    exercises: List<ExchangeExercise>,
    handoff: RoutineExchangeHandoff?,
    onValidate: suspend (String, Map<Int, FoundationId>) -> TemplateReview,
    onReviewInEditor: (TemplateImport) -> Unit,
    onFileCancelled: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<TemplateReview?>(null) }
    var replacements by remember { mutableStateOf(emptyMap<Int, FoundationId>()) }
    var query by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var openingFile by remember { mutableStateOf(false) }
    var editVersion by remember { mutableStateOf(0L) }
    fun updateText(value: String) {
        editVersion += 1
        replacements = emptyMap()
        query = ""
        if (value.length > MAX_TEMPLATE_TEXT) {
            text = ""
            result = TemplateReview.Invalid("Template text exceeds $MAX_TEMPLATE_TEXT characters.")
            return
        }
        text = value
        result = null
    }
    fun validate() {
        if (checking || openingFile) return
        checking = true
        result = null
        val checkedText = text
        val chosenReplacements = replacements
        val checkedVersion = editVersion
        scope.launch {
            try {
                val review = onValidate(checkedText, chosenReplacements)
                if (editVersion == checkedVersion) result = review
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                if (editVersion == checkedVersion) result = TemplateReview.Invalid("Couldn't check this template. Try again.")
            } finally {
                checking = false
            }
        }
    }
    FoundationMutedText("Paste the JSON reply from your AI chat to review it before saving.")
    FitTextField(
        value = text,
        onValueChange = ::updateText,
        placeholder = "Template JSON",
        singleLine = false,
        modifier = Modifier.fillMaxWidth().heightIn(max = 144.dp)
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RoutinePasteButton(handoff, enabled = !openingFile && !checking) { pasted ->
            if (pasted.isNullOrBlank()) result = TemplateReview.Invalid("The clipboard has no template text.")
            else updateText(pasted)
        }
        FitButton("Check template", ::validate, enabled = text.isNotBlank() && !checking && !openingFile)
    }
    if (handoff != null) {
        FitButton(
            "Open template file",
            onClick = {
                if (!openingFile && !checking) {
                    openingFile = true
                    scope.launch {
                        try {
                            when (val opened = handoff.openTemplateFile(MAX_TEMPLATE_TEXT * 4)) {
                                is FoundationResult.Success -> {
                                    val contents = opened.value
                                    if (contents == null) {
                                        onFileCancelled()
                                    } else {
                                        updateText(contents)
                                        if (contents.length <= MAX_TEMPLATE_TEXT) {
                                            openingFile = false
                                            validate()
                                        }
                                    }
                                }
                                is FoundationResult.Failure -> result = TemplateReview.Invalid(opened.error.message)
                            }
                        } catch (cancellation: CancellationException) {
                            throw cancellation
                        } catch (_: Exception) {
                            result = TemplateReview.Invalid("Couldn't open the selected file.")
                        } finally {
                            openingFile = false
                        }
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = !openingFile && !checking,
            style = FitButtonStyle.Secondary
        )
    }
    when (val review = result) {
        is TemplateReview.Invalid -> {
            FoundationText(review.message, style = FitTheme.type.body.copy(color = FitTheme.colors.danger))
            if (replacements.isNotEmpty()) {
                FoundationTextAction("Choose replacements again", onClick = {
                    replacements = emptyMap()
                    validate()
                })
            }
        }
        is TemplateReview.MissingExercise -> {
            FoundationMutedText("Exercise ${review.index + 1} isn't available: ${review.reference}. Choose a replacement.")
            ExchangeExerciseChoices(exercises, query, { query = it }, emptySet()) { id ->
                if (!checking) {
                    replacements = replacements + (review.index to id)
                    query = ""
                    validate()
                }
            }
        }
        is TemplateReview.Ready -> RoutineImportReview(review.value, onReviewInEditor)
        null -> Unit
    }
}

@Composable
private fun RoutineImportReview(imported: TemplateImport, onReviewInEditor: (TemplateImport) -> Unit) {
    val draft = imported.draft
    FoundationText(draft.name, style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
    FoundationMutedText("${draft.exercises.size} exercises • ${draft.exercises.sumOf { it.plannedSets.size }} sets")
    imported.conversions.forEach { FoundationMutedText(it) }
    FitButton("Review in editor", { onReviewInEditor(imported) }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ExchangeExerciseChoices(
    exercises: List<ExchangeExercise>,
    query: String,
    onQueryChange: (String) -> Unit,
    selection: Set<FoundationId>,
    onChoose: (FoundationId) -> Unit
) {
    FitTextField(query, onQueryChange, modifier = Modifier.fillMaxWidth(), placeholder = "Search exercises")
    val matching = exercises.filter {
        it.definition.displayName.contains(query.trim(), ignoreCase = true) ||
            it.definition.equipment.contains(query.trim(), ignoreCase = true)
    }
    if (matching.isEmpty()) FoundationMutedText("No matching exercises")
    matching.take(5).forEach { entry ->
        val selected = entry.definition.id in selection
        Column(
            modifier = Modifier.fillMaxWidth().toggleable(selected, role = Role.Checkbox) { onChoose(entry.definition.id) }
                .padding(vertical = FitTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
        ) {
            FoundationText(if (selected) "✓ ${entry.definition.displayName}" else entry.definition.displayName)
            FoundationMutedText(entry.definition.equipment)
        }
    }
    if (matching.size > 5) FoundationMutedText("Search to see more matches")
}
