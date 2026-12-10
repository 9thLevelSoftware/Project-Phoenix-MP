package com.devil.phoenixproject.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devil.phoenixproject.domain.model.Routine
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month

/** Routines split by the day the routine feed planned them for; [library] holds the undated ones. */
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
