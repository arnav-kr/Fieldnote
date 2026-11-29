package dev.fieldnote

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

internal object VisibleVisits {
    private val range=Regex("""^(\d{1,2}:\d{2}(?:\s*[AP]M)?)\s*[–—-]\s*(\d{1,2}:\d{2}(?:\s*[AP]M)?)$""",RegexOption.IGNORE_CASE)
    private val dates=listOf("EEEE, MMMM d, uuuu","MMM d, uuuu","MMMM d, uuuu","EEEE d MMMM uuuu","EEE, MMM d, uuuu").map {DateTimeFormatter.ofPattern(it,Locale.ENGLISH)}
    fun day(text:String):LocalDate?=when(text.trim().lowercase(Locale.ENGLISH)){
        "today"->LocalDate.now()
        "yesterday"->LocalDate.now().minusDays(1)
        else->dates.firstNotNullOfOrNull { runCatching{LocalDate.parse(text.trim(),it)}.getOrNull() }
    }
    fun visit(lines:List<String>,date:LocalDate,zone:ZoneId):Event?{
        val stamp=lines.mapIndexedNotNull {i,s->range.matchEntire(s)?.let{i to it}}.singleOrNull()?:return null
        if(stamp.first!=1) return null
        val name=lines.first().trim().takeIf{it.length in 2..120 && it.any(Char::isLetter)}?:return null
        fun clock(s:String):LocalTime? {
            val clean=s.uppercase(Locale.ENGLISH).replace(" ","")
            return listOf("h:mma","H:mm").firstNotNullOfOrNull{runCatching{LocalTime.parse(clean,DateTimeFormatter.ofPattern(it,Locale.ENGLISH))}.getOrNull()}
        }
        val a=stamp.second.groupValues[1];val b=stamp.second.groupValues[2]
        if(a.last().isLetter()!=b.last().isLetter()) return null
        val start=clock(a)?:return null;val end=clock(b)?:return null
        if(end<=start)return null
        return Event("maps",date.atTime(start).atZone(zone).toInstant().toEpochMilli(),date.atTime(end).atZone(zone).toInstant().toEpochMilli(),name)
    }
}

class MapsVisitsService:AccessibilityService(){
    private val writer=Executors.newSingleThreadExecutor()
    override fun onInterrupt()=Unit
    override fun onDestroy(){writer.shutdown();super.onDestroy()}
    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        val root=rootInActiveWindow?:return
        if(root.packageName?.toString()!="com.google.android.apps.maps")return
        val groups=mutableListOf<List<String>>()
        val labels=mutableSetOf<String>()
        var visited=0
        fun read(node:AccessibilityNodeInfo,depth:Int):List<String>{
            if(depth>30 || ++visited>800 || !node.isVisibleToUser)return emptyList()
            val own=(node.text?:node.contentDescription)?.toString().orEmpty().lines().map{it.trim()}.filter{it.isNotEmpty()}
            labels.addAll(own)
            val children=(0 until node.childCount).flatMap {node.getChild(it)?.let{child->read(child,depth+1)}.orEmpty()}
            val lines=(own+children).distinct()
            if(lines.size in 2..4)groups.add(lines)
            return lines.take(5)
        }
        read(root,0)
        if(labels.none{it.equals("Your Timeline",true)||it.equals("Timeline",true)})return
        val day=labels.mapNotNull(VisibleVisits::day).distinct().singleOrNull()?:return
        val visits=groups.mapNotNull{VisibleVisits.visit(it,day,ZoneId.systemDefault())}.distinct()
        if(visits.isNotEmpty())writer.execute{val db=Journal.get(this);visits.forEach{db.addObservation("maps_visible",it)}}
    }
}
