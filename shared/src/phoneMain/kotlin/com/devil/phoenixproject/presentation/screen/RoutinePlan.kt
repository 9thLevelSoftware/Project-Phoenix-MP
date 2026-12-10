package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Routine
import com.devil.phoenixproject.presentation.manager.GroupedRoutineHistoryItem
import com.devil.phoenixproject.presentation.manager.HistoryItem
import com.devil.phoenixproject.presentation.manager.SingleSessionHistoryItem
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/** Routines split around a day (usually today) by the date the routine feed planned them for; [library] holds the undated ones. */
data class RoutinePlan(
    val today: List<Routine>,
    val upcoming: List<Routine>,
    val past: List<Routine>,
    val library: List<Routine>,
) {
    val isDated: Boolean get() = today.isNotEmpty() || upcoming.isNotEmpty() || past.isNotEmpty()

    companion object {
        fun of(routines: List<Routine>, scheduledDates: Map<String, LocalDate>, today: LocalDate?): RoutinePlan {
            if (today == null) return RoutinePlan(emptyList(), emptyList(), emptyList(), routines)
            val (dated, library) = routines.partition { it.id in scheduledDates }
            val byDay = dated.groupBy { scheduledDates.getValue(it.id).compareTo(today).coerceIn(-1, 1) }
            return RoutinePlan(
                today = byDay[0].orEmpty().sortedBy { it.name },
                upcoming = byDay[1].orEmpty().sortedWith(compareBy({ scheduledDates.getValue(it.id) }, { it.name })),
                past = byDay[-1].orEmpty().sortedWith(compareByDescending<Routine> { scheduledDates.getValue(it.id) }.thenBy { it.name }),
                library = library,
            )
        }
    }
}

/** A workout saved on a day: a routine run, or a single exercise outside a routine. */
data class LoggedWorkout(val routineId: String?, val name: String)

/** Saved workouts by the local day they started. */
fun loggedWorkoutsByDay(history: List<HistoryItem>, timeZone: TimeZone): Map<LocalDate, List<LoggedWorkout>> =
    history.groupBy(
        keySelector = { Instant.fromEpochMilliseconds(it.timestamp).toLocalDateTime(timeZone).date },
        valueTransform = { item ->
            when (item) {
                is GroupedRoutineHistoryItem -> LoggedWorkout(item.sessions.firstNotNullOfOrNull { it.routineId }, item.routineName)
                is SingleSessionHistoryItem -> LoggedWorkout(item.session.routineId, item.session.exerciseName ?: "Workout")
            }
        },
    )

enum class PlanDayStatus {
    /** Nothing planned or logged. */
    NONE,

    /** A planned routine is still ahead (today or later). */
    PLANNED,

    /** A routine planned for that day was done that day. */
    DONE,

    /** A workout was logged, but not the routine planned for that day. */
    LOGGED,

    /** A routine was planned for a past day and nothing was logged. */
    MISSED,
}

data class PlanDay(val date: LocalDate, val status: PlanDayStatus)

/** Monday of the week holding [date]. */
fun weekStartOf(date: LocalDate): LocalDate = date.minus(DatePeriod(days = date.dayOfWeek.isoDayNumber - 1))

fun planWeek(
    weekStart: LocalDate,
    today: LocalDate,
    scheduledDates: Map<String, LocalDate>,
    logged: Map<LocalDate, List<LoggedWorkout>>,
): List<PlanDay> {
    val plannedByDay = scheduledDates.entries.groupBy({ it.value }, { it.key })
    return (0 until 7).map { offset ->
        val date = weekStart.plus(DatePeriod(days = offset))
        val planned = plannedByDay[date].orEmpty()
        val done = logged[date].orEmpty()
        val status = when {
            done.any { it.routineId != null && it.routineId in planned } -> PlanDayStatus.DONE
            done.isNotEmpty() -> PlanDayStatus.LOGGED
            planned.isEmpty() -> PlanDayStatus.NONE
            date < today -> PlanDayStatus.MISSED
            else -> PlanDayStatus.PLANNED
        }
        PlanDay(date, status)
    }
}

fun weekdayLetter(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "M"
    DayOfWeek.TUESDAY -> "T"
    DayOfWeek.WEDNESDAY -> "W"
    DayOfWeek.THURSDAY -> "T"
    DayOfWeek.FRIDAY -> "F"
    DayOfWeek.SATURDAY -> "S"
    DayOfWeek.SUNDAY -> "S"
}

/** "Wed, Dec 9". */
fun formatPlanDay(date: LocalDate): String {
    val weekday = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
    }
    val month = when (date.month) {
        Month.JANUARY -> "Jan"
        Month.FEBRUARY -> "Feb"
        Month.MARCH -> "Mar"
        Month.APRIL -> "Apr"
        Month.MAY -> "May"
        Month.JUNE -> "Jun"
        Month.JULY -> "Jul"
        Month.AUGUST -> "Aug"
        Month.SEPTEMBER -> "Sep"
        Month.OCTOBER -> "Oct"
        Month.NOVEMBER -> "Nov"
        Month.DECEMBER -> "Dec"
    }
    return "$weekday, $month ${date.day}"
}

@Composable
internal fun RoutineSectionHeader(
    title: String,
    count: Int? = null,
    expanded: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(top = 12.dp, bottom = 4.dp)
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (expanded != null) {
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowRight,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = if (count != null) "$title ($count)" else title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
internal fun PlanDayLabel(date: LocalDate) {
    Text(
        text = formatPlanDay(date),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
    )
}

@Composable
internal fun PlanWeekStrip(
    days: List<PlanDay>,
    today: LocalDate,
    selected: LocalDate,
    onSelect: (LocalDate) -> Unit,
    onPreviousWeek: () -> Unit,
    onNextWeek: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        IconButton(onClick = onPreviousWeek, modifier = Modifier.size(32.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous week")
        }
        days.forEach { day ->
            PlanDayCell(
                day = day,
                isToday = day.date == today,
                isSelected = day.date == selected,
                onClick = { onSelect(day.date) },
                modifier = Modifier.weight(1f),
            )
        }
        IconButton(onClick = onNextWeek, modifier = Modifier.size(32.dp)) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next week")
        }
    }
}

@Composable
private fun PlanDayCell(
    day: PlanDay,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val statusLabel = when (day.status) {
        PlanDayStatus.NONE -> "nothing planned"
        PlanDayStatus.PLANNED -> "planned"
        PlanDayStatus.DONE -> "done"
        PlanDayStatus.LOGGED -> "workout logged"
        PlanDayStatus.MISSED -> "missed"
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .padding(horizontal = 2.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (isSelected) colors.primaryContainer else Color.Transparent)
            .then(if (isToday && !isSelected) Modifier.border(1.dp, colors.primary, MaterialTheme.shapes.medium) else Modifier)
            .selectable(selected = isSelected, onClick = onClick, role = Role.Tab)
            .semantics(mergeDescendants = true) { contentDescription = "${formatPlanDay(day.date)}, $statusLabel" }
            .padding(vertical = 6.dp),
    ) {
        val textColor = if (isSelected) colors.onPrimaryContainer else colors.onSurfaceVariant
        Text(weekdayLetter(day.date.dayOfWeek), style = MaterialTheme.typography.labelSmall, color = textColor)
        Text(
            "${day.date.day}",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        val dot = Modifier.size(8.dp)
        Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
            when (day.status) {
                PlanDayStatus.NONE -> Spacer(dot)
                PlanDayStatus.PLANNED -> Box(dot.border(1.5.dp, colors.primary, CircleShape))
                PlanDayStatus.DONE -> Icon(Icons.Default.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(12.dp))
                PlanDayStatus.LOGGED -> Box(dot.background(colors.tertiary, CircleShape))
                PlanDayStatus.MISSED -> Icon(Icons.Default.Close, contentDescription = null, tint = colors.outline, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
internal fun LoggedWorkoutsLine(workouts: List<LoggedWorkout>) {
    Text(
        text = "Logged: " + workouts.joinToString { it.name },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
