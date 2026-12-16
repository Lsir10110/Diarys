package dev.localdiary.app.feature.review

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.localdiary.app.R
import dev.localdiary.app.data.repo.DiaryRepository
import dev.localdiary.app.domain.model.EntryQuery
import dev.localdiary.app.feature.timeline.*
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkType
import java.time.LocalDate
import java.time.YearMonth
import androidx.compose.foundation.border
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import dev.localdiary.app.core.ClockProvider
import dev.localdiary.app.core.today
import dev.localdiary.app.domain.DiaryDates
import dev.localdiary.app.feature.editor.MetadataDialog
import kotlinx.coroutines.CancellationException

@Composable
internal fun CalendarRoute(
    repository: DiaryRepository,
    clock: ClockProvider,
    onOpen: (String) -> Unit,
    write: (LocalDate) -> Unit,
) {
    var today by remember { mutableStateOf(clock.today()) }
    val vm: TimelineViewModel = viewModel(key = "calendar",
        factory = TimelineViewModel.factory(repository, EntryQuery(day = today)))
    val query by vm.query.collectAsStateWithLifecycle()
    val day = requireNotNull(query?.day)
    val month = YearMonth.from(day)
    var refresh by remember { mutableIntStateOf(0) }
    var counts by remember(month) { mutableStateOf<Map<LocalDate, Int>?>(null) }
    var failed by remember(month) { mutableStateOf(false) }
    var jump by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        today = clock.today()
        refresh++
        vm.refresh()
    }
    LaunchedEffect(month, refresh) {
        failed = false
        try {
            counts = repository.month(month)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val select: (LocalDate) -> Unit = { vm.filter(EntryQuery(day = it)) }
    ReviewList(vm, onOpen, empty = {
        Text(stringResource(R.string.blank_day), style = InkType.emptyBody, color = Ink.colors.muted)
    }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ select(day.minusMonths(1)) }, enabled = month != YearMonth.from(DiaryDates.MIN_DATE)) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.month_before))
                }
                TextButton({ jump = true }, Modifier.weight(1f).testTag("jump_date")) {
                    Text(stringResource(R.string.calendar_month, month.year, month.monthValue),
                        style = InkType.sectionHeading, color = Ink.colors.ink)
                }
                IconButton({ select(day.plusMonths(1)) }, enabled = month != YearMonth.from(DiaryDates.MAX_DATE)) {
                    Icon(painterResource(R.drawable.ic_back), stringResource(R.string.month_after), Modifier.rotate(180f))
                }
                TextButton({ select(today) }) { Text(stringResource(R.string.today), color = Ink.colors.accent) }
            }
            when {
                failed -> TimelineErrorPanel({ refresh++ }, Modifier.fillMaxWidth())
                counts == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> MonthGrid(day, today, counts.orEmpty(), select)
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 12.dp), color = Ink.colors.edge)
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(day.toString(), style = InkType.sectionHeading, color = Ink.colors.ink)
                counts?.let {
                    Text(stringResource(R.string.entries_count, it[day] ?: 0), Modifier.padding(start = 12.dp),
                        style = InkType.chip, color = Ink.colors.muted)
                }
                Spacer(Modifier.weight(1f))
                TextButton({ write(day) }) { Text(stringResource(R.string.write_day), color = Ink.colors.primary) }
            }
        }
    }
    if (jump) MetadataDialog(true, day.toString(), { jump = false }) {
        DiaryDates.parseDate(it)?.let(select)
        jump = false
    }
}

@Composable
private fun MonthGrid(day: LocalDate, today: LocalDate, counts: Map<LocalDate, Int>, select: (LocalDate) -> Unit) {
    val month = YearMonth.from(day)
    val offset = month.atDay(1).dayOfWeek.value - 1
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        stringResource(R.string.weekday_chars).forEach {
            Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center,
                color = Ink.colors.muted, style = InkType.chip)
        }
    }
    repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
        Row(Modifier.fillMaxWidth()) {
            repeat(7) { column ->
                val number = week * 7 + column + 1 - offset
                if (number !in 1..month.lengthOfMonth()) {
                    Spacer(Modifier.weight(1f))
                } else {
                    val date = month.atDay(number)
                    val active = date == day
                    val total = counts[date] ?: 0
                    val description = stringResource(R.string.day_count, date.toString(), total)
                    Column(Modifier.weight(1f).heightIn(min = 52.dp)
                        .semantics { contentDescription = description; selected = active }
                        .clickable { select(date) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        val circle = when {
                            active -> Modifier.background(Ink.colors.primary, CircleShape)
                            date == today -> Modifier.border(1.dp, Ink.colors.accent, CircleShape)
                            else -> Modifier
                        }
                        Box(circle.sizeIn(minWidth = 32.dp, minHeight = 32.dp), contentAlignment = Alignment.Center) {
                            Text("$number", fontSize = 15.sp, lineHeight = 20.sp,
                                color = if (active) Ink.colors.onPrimary else Ink.colors.ink)
                        }
                        if (total > 0) Text("$total", color = Ink.colors.accent, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                }
            }
        }
    }
}
