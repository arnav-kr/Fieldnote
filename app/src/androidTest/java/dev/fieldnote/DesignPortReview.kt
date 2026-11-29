package dev.fieldnote

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class DesignPortReview {
    private val instrument=InstrumentationRegistry.getInstrumentation()
    private val ui=instrument.uiAutomation
    private val c=instrument.targetContext
    private val dir get()=File(c.getExternalFilesDir(null),"design-review").apply{mkdirs()}
    private fun shell(cmd:String){ui.executeShellCommand(cmd).use {android.os.ParcelFileDescriptor.AutoCloseInputStream(it).readBytes()}}
    private fun all():List<AccessibilityNodeInfo>{
        ui.clearCache()
        val nodes=mutableListOf<AccessibilityNodeInfo>()
        fun walk(n:AccessibilityNodeInfo){nodes+=n;for(i in 0 until n.childCount)n.getChild(i)?.let(::walk)}
        ui.rootInActiveWindow?.let(::walk);return nodes
    }
    private fun find(s:String):AccessibilityNodeInfo {
        repeat(35){
            val node=all().firstOrNull { it.isVisibleToUser&&(it.text?.toString()==s||it.contentDescription?.toString()==s) }
            if(node!=null)return node
            SystemClock.sleep(140)
        }
        photo("failed-"+s.replace("/","-"));error("Missing $s in "+ui.rootInActiveWindow?.packageName)
    }
    private fun tap(s:String){
        val node=find(s)
        val r=Rect();node.getBoundsInScreen(r)
        var control:AccessibilityNodeInfo?=node
        while(control!=null && !control.isClickable) control=control.parent
        if(s.endsWith(" replay") || control?.performAction(AccessibilityNodeInfo.ACTION_CLICK)!=true) shell("input tap ${r.centerX()} ${r.centerY()}")
        SystemClock.sleep(450)
    }
    private fun back(){shell("input keyevent 4");SystemClock.sleep(400)}
    private fun photo(s:String){
        val bmp=requireNotNull(ui.takeScreenshot())
        File(dir,"$s.png").outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()
    }
    private fun launch(){c.startActivity(Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK));SystemClock.sleep(700)}
    @Test fun walkthrough(){
        assumeTrue(c.packageName.endsWith(".uireview"))
        c.prefs().edit().remove("welcome").apply();launch()
        find("Get started");SystemClock.sleep(600);photo("01-welcome");SystemClock.sleep(940);photo("01-welcome-motion")
        tap("Say hello to Momo");photo("01-greeting")
        tap("Get started");photo("02-goal");tap("Make more room for focus");photo("03-selected");tap("Continue");photo("04-sources")
        tap("Phone activity");photo("05-rationale");tap("Maybe later");tap("Continue without sources");find("Overview");photo("06-home")
        tap("Patterns");photo("07-empty-patterns");tap("Ask");photo("08-chat")
        tap("Message Momo");shell("input text hello");SystemClock.sleep(500);photo("09-keyboard");back()
        val fileName="Fieldnote-review-${System.currentTimeMillis()}.png"
        val resolver=c.contentResolver
        val uri=requireNotNull(resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,android.content.ContentValues().apply{
            put(android.provider.MediaStore.Images.Media.DISPLAY_NAME,fileName)
            put(android.provider.MediaStore.Images.Media.MIME_TYPE,"image/png")
            put(android.provider.MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Fieldnote-review")
        }))
        try{
            val bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.rgb(190,181,252))
            resolver.openOutputStream(uri)!!.use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            tap("Attach a file or image");SystemClock.sleep(900);photo("10-picker")
            tap(fileName);find("Remove");photo("10b-image-preview");tap("Remove")
            tap("Attach a file or image");tap(fileName);find("Remove");tap("Send message");SystemClock.sleep(600);photo("10c-attachment-sent")
        }finally{resolver.delete(uri,null,null)}
        tap("You");photo("11-profile");tap("Your profile");photo("12-name");tap("Back");find("Saved ideas");tap("Your goal");photo("13-edit-goal");tap("Back");find("Saved ideas")
        tap("Saved ideas");photo("14-saved");tap("Back");tap("Settings");photo("15-settings")
        for(s in listOf("Momo on Home","Check-ins","Connected sources","How Momo answers","Data and sharing","Appearance")){
            tap(s);photo("16-"+s.replace(" ","-"));if(s=="Appearance")tap("Explore sample history") else tap("Back")
        }
    }
    @Test fun sourceReturnsAndCustomGoal(){
        assumeTrue(c.packageName.endsWith(".uireview"))
        c.prefs().edit().remove("welcome").apply();launch()
        tap("Get started");tap("In my own words");photo("27-custom-goal")
        tap("Choose later");tap("Health");tap("Review access");tap("Sleep");photo("28-health-selection");tap("Maybe later")
        tap("Phone activity");tap("Review access")
        repeat(15){if(ui.rootInActiveWindow?.packageName!=c.packageName)return@repeat;SystemClock.sleep(100)}
        back();find("Choose another source");photo("29-permission-return");tap("Choose another source")
        tap("Movement");photo("30-movement");tap("Maybe later");tap("Continue without sources")
        tap("You");tap("Settings");tap("Check-ins");photo("31-checkins");tap("Back")
        tap("How Momo answers");tap("Built-in summaries");photo("32-model-selector")
    }
    @Test fun populatedScreens(){
        assumeTrue(c.packageName.endsWith(".uireview"))
        c.prefs().edit().putBoolean("welcome",true).putString("goal","Make more room for focus").apply()
        launch();tap("You");tap("Settings");tap("Appearance");tap("Explore sample history")
        find("Exit example");photo("17-populated")
        SystemClock.sleep(800);tap("Patterns");photo("21-populated-patterns")
        val pattern=all().firstOrNull {it.text?.contains("on more active days")==true}?.text?.toString()
        assertNotNull("Expected a repeatable sample pattern",pattern)
        tap(requireNotNull(pattern));photo("22-finding");tap("Daily records");photo("22-evidence")
        tap("Back")
        tap("Home");shell("input swipe 550 1940 550 860 450");SystemClock.sleep(450)
        tap("Your day in a nutshell");SystemClock.sleep(1200);photo("23-replay")
        val slider=all().firstOrNull { it.rangeInfo!=null }
        slider?.rangeInfo?.let { info->
            slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,android.os.Bundle().apply{
                putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,info.min+(info.max-info.min)*.25f)
            })
        }
        find("Play replay");tap("Play replay");SystemClock.sleep(600);photo("24-playing-a");SystemClock.sleep(770);photo("25-playing-b");tap("Pause replay");back()
        tap("Ask");tap("How has my week changed?");SystemClock.sleep(1400);photo("26-chat-reply")
        tap("Home")
        for((name,shot) in listOf("Pickups" to "18-pickups","Sleep" to "19-sleep","Steps" to "20-steps")){
            tap("Open $name details");find("What else was happening?");photo(shot)
            back();SystemClock.sleep(500)
            find("Overview")
        }

    }
}
