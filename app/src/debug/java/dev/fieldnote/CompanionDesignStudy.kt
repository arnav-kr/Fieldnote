package dev.fieldnote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider

internal enum class StudyState { FIRST_DAY, DISCOVERY, CORRECTION }
internal class StudyStates : PreviewParameterProvider<StudyState> {
    override val values = StudyState.entries.asSequence()
}

@Composable
private fun StudyPage(direction: String,state: StudyState) {
    val title = when(state) {
        StudyState.FIRST_DAY -> "Your first walk"
        StudyState.DISCOVERY -> "The walk came first"
        StudyState.CORRECTION -> "You were on the bus"
    }
    val detail=when(state) {
        StudyState.FIRST_DAY -> "One journey recorded. Similar days will appear here as your timeline grows."
        StudyState.DISCOVERY -> "Your watch picked up a faster pulse on the walk home. It was already falling when you opened your phone."
        StudyState.CORRECTION -> "You changed this journey from a walk to a bus ride. The original readings are still available."
    }
    val events=remember(state) {
        val rows=fixture(System.currentTimeMillis())
        if(state==StudyState.FIRST_DAY) rows.take(1) else rows
    }
    var selected by remember { mutableStateOf<Event?>(null) }
    FieldTheme {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(direction=="Journal"){
                HorizontalDivider()
                Text("Fieldnote",fontFamily=FontFamily.Serif,style=MaterialTheme.typography.displayMedium)
                Text(title,fontFamily=FontFamily.Serif,style=MaterialTheme.typography.headlineMedium)
                Text(detail)
            } else if(direction=="Landscape"){
                Box(Modifier.fillMaxWidth().height(148.dp)) {
                    Spacer(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer))
                    Momo(Modifier.align(Alignment.BottomEnd).size(72.dp))
                }
                Heading(title)
                Text(detail)
            } else {
                Momo(Modifier.align(Alignment.CenterHorizontally).size(120.dp))
                Surface(shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.padding(20.dp)) { Heading(title); Text(detail) }
                }
            }
            DayReplay(events,date(events.last().end),{selected=it},{selected=it})
            selected?.let { Text(momentLabel(it)+" · "+it.describe()) }
        }
    }
}

@Preview(name="Field journal",showBackground=true)
@Composable internal fun JournalStudy(@PreviewParameter(StudyStates::class) state:StudyState)=StudyPage("Journal",state)
@Preview(name="Living landscape",showBackground=true)
@Composable internal fun LandscapeStudy(@PreviewParameter(StudyStates::class) state:StudyState)=StudyPage("Landscape",state)
@Preview(name="Character daybook",showBackground=true)
@Composable internal fun DaybookStudy(@PreviewParameter(StudyStates::class) state:StudyState)=StudyPage("Daybook",state)
