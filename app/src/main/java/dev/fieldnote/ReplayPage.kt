package dev.fieldnote

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.*
import kotlinx.coroutines.*

/** The places a day stopped at, in order, with coordinates (consecutive repeats removed). */
internal fun dayStops(rows:List<Event>,day:LocalDate):List<Triple<String,Double,Double>>{
    val window=dayWindow(day,ZoneId.systemDefault(),System.currentTimeMillis())
    val moving=setOf("Journey","In motion","Route point","Location fix","Maps visit")
    return rows.filter{it.source=="location" && it.title !in moving && it.end>=window.start && it.start<=window.end}.sortedBy{it.start}.mapNotNull{e->
        val p=e.detail.substringBefore(" ±").split(',');val lat=p.getOrNull(0)?.trim()?.toDoubleOrNull();val lon=p.getOrNull(1)?.trim()?.toDoubleOrNull()
        if(lat==null||lon==null)null else Triple(e.title,lat,lon)
    }.fold(mutableListOf()){acc,s->if(acc.lastOrNull()?.first!=s.first)acc+=s;acc}
}

/** A Google Maps directions link through the day's stops (opens the Maps app when installed). */
internal fun googleMapsRoute(stops:List<Triple<String,Double,Double>>):String{
    fun at(s:Triple<String,Double,Double>)="${s.second},${s.third}"
    val middle=stops.drop(1).dropLast(1).take(8)
    return "https://www.google.com/maps/dir/?api=1&origin=${at(stops.first())}&destination=${at(stops.last())}"+
        (if(middle.isEmpty())"" else "&waypoints="+middle.joinToString("%7C"){at(it)})+"&travelmode=driving"
}

/** Maps journal events onto the same chapter schema used by the approved replay. */
internal fun replayData(rows:List<Event>,day:LocalDate):Pair<JSONArray,JSONArray>{
    val window=dayWindow(day,ZoneId.systemDefault(),System.currentTimeMillis())
    val events=rows.filter { it.start<=window.end && it.end>=window.start }.sortedBy {it.start}
    // Heart readings never get a chapter of their own: they ride along with whatever else is happening.
    val chapters=events.filter {it.source in setOf("app","google","location","maps","sleep","orientation")}
        .groupBy { ((it.start-window.start).coerceAtLeast(0)/MIN).toInt() }
    val fixes=events.filter {it.source in setOf("location","maps")}.mapNotNull {e->
        val parts=e.detail.removePrefix("geo:").replace("°","").substringBefore(" ±").split(',')
        val lat=parts.getOrNull(0)?.trim()?.toDoubleOrNull()?:return@mapNotNull null
        val lon=parts.getOrNull(1)?.trim()?.toDoubleOrNull()?:return@mapNotNull null
        Triple(e.start,lat,lon)
    }
    fun visitKey(e:Event):Pair<Int,Int>?{
        if(e.title !in setOf("Location fix","Maps visit")) return null
        val parts=e.detail.removePrefix("geo:").replace("°","").substringBefore(" ±").split(',')
        val lat=parts.getOrNull(0)?.trim()?.toDoubleOrNull()?:return null
        val lon=parts.getOrNull(1)?.trim()?.toDoubleOrNull()?:return null
        return (lat*800).roundToInt() to (lon*800).roundToInt()
    }
    val familiar=rows.mapNotNull { e->visitKey(e)?.let {it to date(e.start)} }.groupBy({it.first},{it.second})
        .filterValues {it.distinct().size>=2}.keys.sortedWith(compareBy({it.first},{it.second}))
    val minLat=fixes.minOfOrNull {it.second}?:0.0;val maxLat=fixes.maxOfOrNull {it.second}?:0.0
    val minLon=fixes.minOfOrNull {it.third}?:0.0;val maxLon=fixes.maxOfOrNull {it.third}?:0.0
    val lonScale=cos(Math.toRadians((minLat+maxLat)/2)).coerceAtLeast(.01)
    val scale=min(245/max((maxLon-minLon)*lonScale,.0001),85/max(maxLat-minLat,.0001))
    val timeline=JSONArray();val steps=JSONArray()
    val stepRecords=events.filter{it.source=="steps"}.sortedBy{it.end}
    var stepIndex=0
    var stepTotal=0.0
    val latest=mutableMapOf<String,Event>()
    var latestLocation:Event?=null
    var fixIndex=0
    val hearts=events.filter{it.source=="heart"}
    var heartIndex=0
    val chapterTimes=chapters.values.map{b->b.maxOf{it.start}}
    chapters.entries.forEachIndexed { chapterIndex,(minute,batch)->
        val time=batch.maxOf {it.start}
        val until=chapterTimes.getOrNull(chapterIndex+1)?:time
        for(e in batch){
            latest[e.source]=e
            if(e.source=="maps"||e.source=="location")latestLocation=e
        }
        while(fixIndex<fixes.size && fixes[fixIndex].first<=time)fixIndex++
        val fix=fixes.getOrNull(fixIndex-1)
        val location=latestLocation
        val activity=listOfNotNull(latest["app"],latest["google"]).filter{time in it.start..max(it.end,it.start+MIN)}.maxByOrNull{it.start}
        while(heartIndex<hearts.size && hearts[heartIndex].start<=time)heartIndex++
        // The nearest reading within 10 minutes either side, so a moment between two readings still has a pulse.
        // A chapter stays on screen until the next one, so it shows the typical (median) reading of that stretch: a
        // night reads as resting, a gym session as the workout. Otherwise the nearest reading within 10 minutes.
        val during=hearts.subList(heartIndex,hearts.size).takeWhile{it.start<until}.map{it.value}.sorted()
        val pulse=if(during.size>=3) during[during.size/2] else listOfNotNull(hearts.getOrNull(heartIndex-1),hearts.getOrNull(heartIndex)).filter{kotlin.math.abs(it.start-time)<=10*MIN}.minByOrNull{kotlin.math.abs(it.start-time)}?.value
        while(stepIndex<stepRecords.size && stepRecords[stepIndex].end<=time)stepTotal+=stepRecords[stepIndex++].value
        val moving=setOf("Journey","In motion","Route point")
        val nextStay=if(location?.title in moving) events.firstOrNull{it.source=="location" && it.start>time && it.title !in moving && it.title !in setOf("Location fix","Maps visit")}?.title else null
        val label=when {
            batch.any{it.source=="sleep"}->"Recorded rest"
            nextStay!=null->"On the way to $nextStay"
            batch.any{it.source=="location" && it.title !in moving && it.title !in setOf("Location fix","Maps visit")}->"At "+batch.last{it.source=="location"}.title
            location?.title in setOf("Journey","In motion","Route point") && activity!=null->"Phone time on the move"
            batch.any{it.source=="location"||it.source=="maps"}->"A change of place"
            batch.any{it.source=="google" && it.title.startsWith("Searched",true)}->"Looking something up"
            batch.any{it.source=="google" && it.title.startsWith("Watched",true)}->"Watching a video"
            activity!=null->momentLabel(activity)
            batch.any{it.source=="steps"}->"Movement check"
            else->"Phone position"
        }
        val row=JSONArray().put(minute).put(location?.let { e->
                val index=familiar.indexOf(visitKey(e))
                when {index>=0 -> "Frequent place "+(index+1)
                    e.title in setOf("Location fix","Route point","In motion","Maps visit")->""
                    else->momentLabel(e)}
            }.orEmpty())
            .put(label).put(when(location?.title){"Route point"->"Moving";"In motion"->if(location.value in 0.8..2.1)"Walking" else "Moving";else->""}).put(latest["orientation"]?.takeIf {time-it.start in 0..5*MIN}?.title.orEmpty())
            .put(activity?.let(::momentLabel)?:if(batch.any{it.source=="sleep"}||latest["sleep"]?.let{time in it.start..it.end}==true)"Phone down · asleep" else "Phone idle").put(activity?.let {observationSource(it.source)}?:"Not in use")
            .put(pulse?.roundToInt()?:JSONObject.NULL)
            .put(fix?.let { 180+(it.third-(minLon+maxLon)/2)*lonScale*scale }?:JSONObject.NULL)
            .put(fix?.let { 120-(it.second-(minLat+maxLat)/2)*scale }?:JSONObject.NULL)
        timeline.put(row);steps.put(if(stepIndex==0)JSONObject.NULL else stepTotal.roundToInt())
    }
    return timeline to steps
}

@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun ReplayPage(rows:List<Event>,day:LocalDate,demo:Boolean,back:()->Unit){
    val c=LocalContext.current
    val data=remember(day,demo){replayData(rows,day)}
    if(data.first.length()==0){
        Column{FieldBack(back);Heading("Your day in a nutshell");EmptyNote("Your replay starts here","Recorded moments will appear together on one timeline.")}
        return
    }
    val light=LocalFieldPalette.current.light
    val stops=remember(day,rows){dayStops(rows,day)}
    val document=remember(data,light){
        fun asset(name:String)=c.assets.open("replay/$name").bufferedReader().use{it.readText()}
        val css=asset("replay.css")+asset("controls.css")+replayThemeCss(light)
        val json=android.util.Base64.encodeToString(("["+data.first+","+data.second+"]").toByteArray(),android.util.Base64.NO_WRAP)
        asset("replay.html").substringBefore("<link rel=")+
            "<style>$css</style><main></main><script>const [episodes,stepSamples]=JSON.parse(new TextDecoder().decode(Uint8Array.from(atob('$json'),c=>c.charCodeAt(0))));window.dayCaption='${day.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM"))} · "+(if(demo)"Sample history" else "Your timeline")+"';window.mapsLink="+(stops.size>=2)+";</script><script>"+asset("replay.js")+"</script></html>"
    }
    var titles by remember(data){mutableStateOf("")}
    LaunchedEffect(data){
        val provider=c.provider()
        if(provider !in setOf(Provider.DEVICE,Provider.OLLAMA))return@LaunchedEffect
        val categories=(0 until data.first.length()).map{data.first.getJSONArray(it).getString(2)}.distinct()
        val messages=JSONArray().put(JSONObject().put("role","system").put("content","Give each observed activity category a natural short replay chapter title. Preserve its meaning. No inferred purpose, mood, destination or diagnosis. Return a JSON object mapping each input phrase to a title of at most five words."))
            .put(JSONObject().put("role","user").put("content",JSONArray(categories).toString()))
        val result=withContext(Dispatchers.IO){runCatching{jsonObjectIn(modelReply(c,provider,c.prefs().getString("model","").orEmpty(),messages,true) {})}.getOrNull()}
        if(result!=null){
            val valid=JSONObject()
            categories.forEach{key->val value=result.optString(key).trim();if(value.length in 2..44 && value.all{it.isLetterOrDigit()||it in " -’'"})valid.put(key,value)}
            titles=valid.toString()
        }
    }
    val goBack by rememberUpdatedState(back)
    AndroidView(modifier=Modifier.fillMaxSize(),factory={context->
        WebView(context).apply {
            setBackgroundColor(if(light)AndroidColor.rgb(244,244,247) else AndroidColor.rgb(9,9,9))
            settings.javaScriptEnabled=true;settings.allowFileAccess=false;settings.allowContentAccess=false;settings.blockNetworkLoads=true
            webViewClient=object:WebViewClient(){
                override fun onPageFinished(view:WebView,url:String){if(titles.isNotEmpty())view.evaluateJavascript("window.nameChapters?.("+titles+")",null)}
                override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                    if(request.isForMainFrame && request.url.path=="/sample-week.html")goBack()
                    if(request.url.path=="/open-maps")runCatching{context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(googleMapsRoute(stops))))}
                    return true
                }
            }
        }
    },onRelease={it.stopLoading();it.destroy()},update={if(it.tag!==document){it.tag=document;it.loadDataWithBaseURL("https://fieldnote.invalid/",document,"text/html","utf-8",null)}else if(titles.isNotEmpty())it.evaluateJavascript("window.nameChapters?.("+titles+")",null)})
}

/**
 * The replay is a web page with a dark stylesheet. In the light theme these rules are added after it, so the page
 * matches the app: off-white canvas, white cards, dark text and the bold accent.
 */
internal fun replayThemeCss(light:Boolean):String = if(!light) "" else """
html{color-scheme:light}body,main{background:#f4f4f7;color:#111114}
header span,small,.ends,.replay-info p{color:#5d5d66}
header a{background:#ffffff;color:#111114;box-shadow:0 2px 10px rgba(0,0,0,.08)}
.play{background:#6c4dff;color:#ffffff}
.scene{background:#ffffff;box-shadow:0 4px 18px rgba(27,16,96,.08)}.scene text{fill:#111114}.scene .initial{fill:#efeaff}
.scene .map-label text{fill:#5d5d66}.device-strip{background:#eeeef3}.scene .device-strip svg{color:#6c4dff}
.device-strip .activity{color:#3a3a44}.scene-status{background:#ffffff;color:#111114}
.vitals{background:#ffffff;box-shadow:0 4px 18px rgba(27,16,96,.08)}.vitals div+div{border-left-color:#e3e3ea}
.heart{color:#eb1f62}
.marks{background:linear-gradient(to right,#6c4dff var(--played),#dcdce3 var(--played))}.marks i{background:#ffffff}
.rail input::-webkit-slider-thumb{border-color:#ffffff;background:#6c4dff}.rail input::-moz-range-thumb{background:#6c4dff}
.chapters button{background:#ffffff;color:#111114;box-shadow:0 2px 10px rgba(0,0,0,.06)}
.chapters [aria-pressed=true]{background:#6c4dff;color:#ffffff}.chapters [aria-pressed=true] small{color:#e9e4ff}
:focus-visible{outline-color:#6c4dff}
.bubble.mine{background:#6c4dff;color:#ffffff}.bubble.momo{background:#ffffff;color:#111114}.bubble small{color:#6c4dff}
.composer{background:#ffffff}.composer button{background:#6c4dff;color:#ffffff}.composer .attach{color:#5d5d66}
.prompts button{background:#ffffff;color:#111114}
.maps{background:#ffffff;color:#6c4dff;box-shadow:0 2px 10px rgba(0,0,0,.06)}
"""
