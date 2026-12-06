package com.devil.phoenixproject.presentation.components.exercisepicker

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ColumnScope
import com.devil.phoenixproject.presentation.components.PhoenixScreenDefaults
import com.devil.phoenixproject.presentation.components.PhoenixRowSurface
import com.devil.phoenixproject.presentation.components.PhoenixMutedText
import com.devil.phoenixproject.presentation.components.PhoenixButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.devil.phoenixproject.presentation.components.LoadingIndicator
import com.devil.phoenixproject.presentation.components.LoadingIndicatorSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.data.repository.ExerciseImageEntity
import com.devil.phoenixproject.data.repository.ExerciseRepository
import com.devil.phoenixproject.domain.model.Exercise
import com.devil.phoenixproject.util.rethrowIfCancellation
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import projectphoenix.shared.generated.resources.*
import projectphoenix.shared.generated.resources.Res

/**
 * Grouped exercise list with sticky alphabetical headers and alphabet strip navigation.
 */
@Composable
fun GroupedExerciseList(
    exercises: List<Exercise>,
    exerciseRepository: ExerciseRepository,
    onExerciseSelected: (Exercise) -> Unit,
    onToggleFavorite: (Exercise) -> Unit,
    onShowVideo: (Exercise, List<ExerciseImageEntity>) -> Unit,
    enableVideoPlayback: Boolean = true,
    onEditExercise: ((Exercise) -> Unit)? = null,
    onViewExerciseDetail: ((Exercise) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    /** Row name typography forwarded to each exercise row. Defaults to titleMedium (#363). */
    rowNameStyle: TextStyle = MaterialTheme.typography.titleMedium,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier,
    emptyContent: @Composable () -> Unit = {},
    /** False lists [exercises] in their given order, with no letter headers or alphabet strip. */
    grouped: Boolean = true,
    /** Issue #1358 SD9: bumped after media save/removal so rows re-query images (same-id refresh). */
    mediaRefreshTick: Int = 0,
) {
    val coroutineScope = rememberCoroutineScope()

    // Track which exercise row is currently revealed (only one at a time)
    var revealedExerciseId by remember { mutableStateOf<String?>(null) }

    if (exercises.isEmpty()) {
        emptyContent()
        return
    }

    val groupedExercises: Map<Char, List<Exercise>> = remember(exercises) {
        groupExercisesByInitial(exercises)
    }

    val sectionIndices: Map<Char, Int> = remember(groupedExercises) {
        var index = 0
        groupedExercises.mapValues { (_, list: List<Exercise>) ->
            val sectionIndex = index
            index += 1 + list.size // header + items
            sectionIndex
        }
    }

    val exerciseDetailLabel = if (onViewExerciseDetail != null) {
        stringResource(Res.string.cd_exercise_history_detail)
    } else {
        null
    }

    val exerciseRow: @Composable (Exercise) -> Unit = { exercise: Exercise ->
        ExerciseItemWithImage(
            exercise = exercise,
            exerciseRepository = exerciseRepository,
            enableVideoPlayback = enableVideoPlayback,
            mediaRefreshTick = mediaRefreshTick,
            rowNameStyle = rowNameStyle,
            customEquipmentOverlay = customEquipmentOverlay,
            onSelect = { onExerciseSelected(exercise) },
            onToggleFavorite = { onToggleFavorite(exercise) },
            onShowVideo = { images -> onShowVideo(exercise, images) },
            onLongPress = when {
                exercise.isCustom && onEditExercise != null -> { { onEditExercise(exercise) } }
                onViewExerciseDetail != null -> { { onViewExerciseDetail(exercise) } }
                else -> null
            },
            onLongPressLabel = when {
                exercise.isCustom && onEditExercise != null -> null
                else -> exerciseDetailLabel
            },
            // The history button only appears where holding the row already opens history.
            onViewHistory = onViewExerciseDetail
                ?.takeUnless { exercise.isCustom && onEditExercise != null }
                ?.let { view -> { view(exercise) } },
            isRevealed = exercise.id == revealedExerciseId,
            onRevealChange = { revealed ->
                revealedExerciseId = if (revealed) exercise.id else null
            },
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PhoenixScreenDefaults.HorizontalPadding,
                end = if (grouped) 52.dp else PhoenixScreenDefaults.HorizontalPadding,
                bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.RowSpacing),
        ) {
            if (grouped) {
                groupedExercises.forEach { (letter: Char, exerciseList: List<Exercise>) ->
                    stickyHeader(key = "header_$letter") {
                        LetterHeader(letter = letter.toString())
                    }

                    items(
                        items = exerciseList,
                        key = { exercise: Exercise -> exercise.id ?: exercise.name },
                    ) { exercise: Exercise -> exerciseRow(exercise) }
                }
            } else {
                items(
                    items = exercises,
                    key = { exercise: Exercise -> exercise.id ?: exercise.name },
                ) { exercise: Exercise -> exerciseRow(exercise) }
            }
        }

        // Alphabet strip overlay
        if (grouped) {
            AlphabetStrip(
                letters = groupedExercises.keys.toList(),
                onLetterTap = { letter ->
                    revealedExerciseId = null // Close any revealed row when jumping
                    sectionIndices[letter]?.let { index ->
                        coroutineScope.launch {
                            listState.animateScrollToItem(index)
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp),
            )
        }
    }
}

@Composable
private fun ExerciseItemWithImage(
    exercise: Exercise,
    exerciseRepository: ExerciseRepository,
    enableVideoPlayback: Boolean,
    mediaRefreshTick: Int = 0,
    rowNameStyle: TextStyle = MaterialTheme.typography.titleMedium,
    customEquipmentOverlay: Map<String, String> = emptyMap(),
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShowVideo: (List<ExerciseImageEntity>) -> Unit,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
    isRevealed: Boolean = false,
    onRevealChange: (Boolean) -> Unit = {},
    onViewHistory: (() -> Unit)? = null,
) {
    var images by remember { mutableStateOf<List<ExerciseImageEntity>>(emptyList()) }
    var isLoadingImage by remember { mutableStateOf(enableVideoPlayback) }

    LaunchedEffect(exercise.id, enableVideoPlayback, mediaRefreshTick) {
        if (!enableVideoPlayback) {
            images = emptyList()
            isLoadingImage = false
            return@LaunchedEffect
        }
        isLoadingImage = true
        try {
            exercise.id?.let {
                images = exerciseRepository.getImages(it)
            }
            isLoadingImage = false
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            isLoadingImage = false
        }
    }

    val thumbnailUrl = remember(images, enableVideoPlayback) {
        if (enableVideoPlayback) images.firstOrNull()?.url else null
    }

    SwipeableExerciseRow(
        exercise = exercise,
        thumbnailUrl = thumbnailUrl,
        isLoadingThumbnail = isLoadingImage,
        rowNameStyle = rowNameStyle,
        customEquipmentOverlay = customEquipmentOverlay,
        onSelect = onSelect,
        onToggleFavorite = onToggleFavorite,
        onLongPress = onLongPress,
        onLongPressLabel = onLongPressLabel,
        onViewHistory = onViewHistory,
        onThumbnailClick = if (enableVideoPlayback && images.isNotEmpty()) {
            { onShowVideo(images) }
        } else {
            null
        },
        isRevealed = isRevealed,
        onRevealChange = onRevealChange,
    )
}

/**
 * Empty state for when no exercises match filters.
 */
@Composable
fun ExerciseListEmptyState(
    hasActiveFilters: Boolean,
    showCustomOnly: Boolean,
    customExerciseCount: Int,
    enableCustomExercises: Boolean,
    onClearFilters: () -> Unit,
    onCreateExercise: () -> Unit,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().padding(horizontal = PhoenixScreenDefaults.HorizontalPadding),
        contentAlignment = Alignment.Center,
    ) {
        when {
            showCustomOnly && customExerciseCount == 0 -> {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing),
                ) {
                    EmptyMessageCard {
                        EmptyTitle(stringResource(Res.string.empty_custom_exercises_title))
                        // Issue #1225 (ADR-5): the create affordance only belongs to hosts that
                        // can actually create. A create-disabled host (Tag exercise, Profile's
                        // picker) shows the title alone instead of telling users to create.
                        if (enableCustomExercises) {
                            PhoenixMutedText(
                                stringResource(Res.string.empty_custom_exercises_subtitle),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (enableCustomExercises) {
                        PhoenixButton(
                            label = stringResource(Res.string.create_exercise),
                            onClick = onCreateExercise,
                            modifier = Modifier.fillMaxWidth(),
                            icon = Icons.Default.Add,
                            height = 60.dp,
                        )
                    }
                }
            }

            hasActiveFilters -> {
                Column(verticalArrangement = Arrangement.spacedBy(PhoenixScreenDefaults.SectionSpacing)) {
                    EmptyMessageCard { EmptyTitle(stringResource(Res.string.empty_no_exercises_found)) }
                    PhoenixButton(
                        label = stringResource(Res.string.clear_filters),
                        onClick = onClearFilters,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            else -> {
                if (isLoading) {
                    EmptyMessageCard {
                        LoadingIndicator(LoadingIndicatorSize.Medium)
                        EmptyTitle(stringResource(Res.string.loading_exercises))
                    }
                } else {
                    EmptyMessageCard { EmptyTitle(stringResource(Res.string.empty_no_exercises_found)) }
                }
            }
        }
    }
}

@Composable
private fun EmptyMessageCard(content: @Composable ColumnScope.() -> Unit) {
    PhoenixRowSurface(shape = MaterialTheme.shapes.medium) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun EmptyTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

/** Section key for exercises whose name has no first character (#774). */
internal const val UNNAMED_EXERCISE_SECTION = '#'

/**
 * Groups exercises under the upper-cased first character of their name, sections sorted.
 *
 * Issue #774: `name.first()` threw NoSuchElementException for an exercise with a blank name,
 * which crashed the picker while composing, right after "Add Exercise". Blank names are
 * reachable through stale routine rows and backup restores, so they get their own section.
 */
internal fun groupExercisesByInitial(exercises: List<Exercise>): Map<Char, List<Exercise>> = exercises
    .groupBy { exercise -> exercise.name.trim().firstOrNull()?.uppercaseChar() ?: UNNAMED_EXERCISE_SECTION }
    .toList()
    .sortedBy { it.first }
    .toMap()
