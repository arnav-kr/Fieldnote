package dev.fieldnote

import java.time.ZoneId

/** Sample mode feeds the same screens as the journal and never writes these records to it. */
internal fun sampleHistory(now:Long):List<Event>{
    val today=date(now)
    val zone=ZoneId.systemDefault()
    val records=mutableListOf<Event>()
    for(offset in 21 downTo 1){
        val day=today.minusDays(offset.toLong())
        val start=day.atStartOfDay(zone).toInstant().toEpochMilli()
        val busy=offset%3!=0
        val sleep=if(busy)389 else 456
        records+=Event("sleep",start+7*60*MIN-sleep*MIN,start+7*60*MIN,"Sleep")
        records+=Event("steps",start+8*60*MIN,start+18*60*MIN,"Steps",if(busy)4200.0 else 7800.0)
        val duration=if(busy)72 else 31
        records+=Event("app",start+20*60*MIN,start+(20*60+duration)*MIN,"Video")
        repeat(if(busy)46 else 28){ i->
            val time=start+(8*60+i*12)*MIN
            records+=Event("pickup",time,time,"Phone unlocked",1.0)
        }
    }
    // A short journey ending now gives the replay review real, synchronized sample records.
    val route=listOf(12.9710 to 77.5950,12.9714 to 77.5953,12.9717 to 77.5959,12.9720 to 77.5964)
    route.forEachIndexed {i,(lat,lon)->
        val time=now-(12-3*i)*MIN
        records+=Event("location",time,time,if(i==0)"Home" else if(i==3)"Market" else "In motion",detail="$lat,$lon ±12 m")
        records+=Event("heart",time,time,"Heart rate",(76+i*5).toDouble())
        records+=Event("steps",time-MIN,time,"Steps",145.0)
    }
    records+=Event("app",now-12*MIN,now-3*MIN,"Maps")
    return (records.mapIndexed { i,e->e.copy(id=-100L-i,seen=e.end) }+fixture(now)).sortedBy {it.start}
}
