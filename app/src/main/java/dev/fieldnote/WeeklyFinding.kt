package dev.fieldnote

import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

internal data class WeekContrast(val monday:LocalDate,val high:List<Pair<Event,Double>>,val low:List<Pair<Event,Double>>){
    val difference get()=high.map { it.second }.average()-low.map { it.second }.average()
}
internal data class WeeklyFinding(val title:String,val comparison:String,val unit:String,val weeks:List<WeekContrast>,val idea:String)

internal fun sleepMillis(records:List<Event>):Long {
    var through=Long.MIN_VALUE
    var sum=0L
    for(e in records.sortedBy{it.start}){
        val start=maxOf(through,e.start)
        if(e.end>start){sum+=e.end-start;through=e.end}
    }
    return sum
}

/** Compare only days with both sources. A missing measurement is never a zero. */
internal fun weeklyFinding(rows:List<Event>,goal:String):WeeklyFinding?{
    val sleepGoal=Regex("sleep|tired|rest|energy",RegexOption.IGNORE_CASE).containsMatchIn(goal)
    val moveGoal=Regex("move|walk|step|active",RegexOption.IGNORE_CASE).containsMatchIn(goal)
    val outcome=if(sleepGoal)"sleep" else if(moveGoal)"steps" else "app"
    val context=if(outcome=="app")"steps" else "app"
    val dayRows=rows.groupBy { date(it.end) }
    fun amount(events:List<Event>,source:String)=if(source=="sleep")sleepMillis(events)/60000.0 else if(source=="steps")events.sumOf { it.value } else events.sumOf { (it.end-it.start).coerceAtLeast(0) }/60000.0
    val complete=dayRows.mapNotNull { (d,events)->
        val x=events.filter { it.source==context };val y=events.filter { it.source==outcome && (outcome!="sleep" || it.end>it.start) }
        if(x.isEmpty()||y.isEmpty())null else Triple(d,amount(x,context),y.first() to amount(y,outcome))
    }
    if(complete.size<6)return null
    val median=complete.map { it.second }.sorted().let { (it[(it.size-1)/2]+it[it.size/2])/2 }
    val groups=complete.groupBy { it.first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }.toSortedMap()
    val weeks=groups.mapNotNull { (m,days)->
        val (hi,lo)=days.partition { it.second>median }
        if(hi.isEmpty()||lo.isEmpty())null else WeekContrast(m,hi.map { it.third },lo.map { it.third })
    }
    if(weeks.size<2)return null
    val sign=weeks.count { it.difference>0 } >= weeks.count { it.difference<0 }
    val agree=weeks.count { if(sign) it.difference>0 else it.difference<0 }
    if(agree<2||agree*3<weeks.size*2)return null
    val relationship=when(outcome){"sleep"->if(sign)"Longer sleep" else "Shorter sleep";"steps"->if(sign)"More steps" else "Fewer steps";else->if(sign)"More phone time" else "Less phone time"}
    val contextName=if(context=="steps")"more active days" else "days with more phone use"
    val idea=when(outcome){"sleep"->"Compare your evening routine on two nights with different sleep lengths.";"steps"->"Look for a gap to move on a day with more phone use.";else->"Try a movement break before your next long phone session."}
    return WeeklyFinding("$relationship on $contextName","Days above your usual ${if(context=="steps") "step count" else "phone time"} compared with the other recorded days.",if(moveGoal && !sleepGoal)"steps" else "min",weeks,idea)
}
