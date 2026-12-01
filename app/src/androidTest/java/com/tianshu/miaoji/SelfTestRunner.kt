package com.tianshu.miaoji

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import android.database.sqlite.SQLiteDatabase
import android.database.DatabaseErrorHandler
import android.media.MediaPlayer

class SelfTestRunner:Instrumentation(){
 private var screenPreviewStartup=false
 private var audioMedia=false
 private var recordingProcessing=false
 private var noiseSettings=false
 private var accountHttp=false
 private var oauthLoopback=false
 private var screenOrientation=false
 private var imageCrop=false
 private var recordingSchedule=false
 private var transcriptCache=false
 private var dailyScreen=false
 private var serverSpeech=false
 override fun onCreate(arguments:Bundle?){screenPreviewStartup=arguments?.getString("screenPreviewStartup")=="true";audioMedia=arguments?.getString("audioMedia")=="true";recordingProcessing=arguments?.getString("recordingProcessing")=="true";noiseSettings=arguments?.getString("noiseSettings")=="true";serverSpeech=arguments?.getString("serverSpeech")=="true";transcriptCache=arguments?.getString("transcriptCache")=="true";accountHttp=arguments?.getString("accountHttp")=="true";oauthLoopback=arguments?.getString("oauthLoopback")=="true";screenOrientation=arguments?.getString("screenOrientation")=="true";imageCrop=arguments?.getString("imageCrop")=="true";recordingSchedule=arguments?.getString("recordingSchedule")=="true";dailyScreen=arguments?.getString("dailyScreen")=="true";super.onCreate(arguments);start()}
 override fun onStart(){if(screenPreviewStartup){val (code,output)=ScreenPreviewStartupCheck.run(targetContext);finish(code,output);return};if(audioMedia){val (code,output)=AudioMediaCheck.run(targetContext);finish(code,output);return};if(recordingProcessing){val (code,output)=RecordingProcessingCheck.run(targetContext);finish(code,output);return};if(noiseSettings){val (code,result)=NoiseSettingCheck.run(targetContext);finish(code,result);return};if(serverSpeech){val (code,output)=BackendSpeechCheck.run(targetContext);finish(code,output);return};if(transcriptCache){val (status,result)=TranscriptCacheCheck.run(targetContext);finish(status,result);return};val result=Bundle();var status=Activity.RESULT_OK
  if(dailyScreen){val (screenStatus,screenResult)=DailyScreenCheck.run(targetContext);finish(screenStatus,screenResult);return}
  if(accountHttp){val (httpStatus,httpResult)=AccountIntegrationCheck.run(targetContext);finish(httpStatus,httpResult);return}
  if(oauthLoopback){val (oauthStatus,oauthResult)=OAuthIntegrationCheck.run();finish(oauthStatus,oauthResult);return}
  if(imageCrop){val (cropStatus,cropResult)=ImageCropCheck.run(targetContext);finish(cropStatus,cropResult);return}
  if(recordingSchedule){val (scheduleStatus,scheduleResult)=RecordingScheduleCheck.run(targetContext);finish(scheduleStatus,scheduleResult);return}
  if(screenOrientation){
   try{
    val pixels=IntArray(240*240){0xff000000.toInt() or it}
    val original=android.graphics.Bitmap.createBitmap(pixels,240,240,android.graphics.Bitmap.Config.ARGB_8888)
    val flipped=ScreenOrientation.apply(original,true)
    for(y in 0 until 240)for(x in 0 until 240){
     val expected=pixels[(239-y)*240+239-x]
     check(flipped.getPixel(x,y)==expected){"Incorrect orientation at $x,$y"}
     check(original.getPixel(x,y)==pixels[y*240+x]){"Source modified"}
    }
    val restored=ScreenOrientation.apply(flipped,true)
    check(restored.sameAs(original));check(ScreenOrientation.apply(original,false)===original)
    val readbackPreview=ScreenOrientation.preview(flipped,true,true)
    val draftPreview=ScreenOrientation.preview(original,true,false)
    check(readbackPreview.sameAs(original)){"Readback artwork shifted from the face center"}
    check(draftPreview===original&&draftPreview.sameAs(readbackPreview)){"Draft preview differs from device readback"}
    check(ScreenOrientation.preview(original,false,true)===original)
    listOf(original,flipped,restored,readbackPreview,draftPreview).distinct().forEach{it.recycle()}
    result.putString("stream","\nFull circular face rotation, upright unshifted readback/draft artwork and round trip: PASS\n")
   }catch(t:Throwable){status=Activity.RESULT_CANCELED;result.putString("stream","\nFAIL: "+t.javaClass.simpleName+"\n")}
   finish(status,result);return
  }
  try {
   val base=targetContext
   val isolated=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=base.getSharedPreferences("test_isolated_"+name,mode)
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?):SQLiteDatabase=base.openOrCreateDatabase("test_isolated_"+name,mode,factory)
    override fun openOrCreateDatabase(name:String,mode:Int,factory:SQLiteDatabase.CursorFactory?,errorHandler:DatabaseErrorHandler?):SQLiteDatabase=base.openOrCreateDatabase("test_isolated_"+name,mode,factory,errorHandler)
   }
   val store=AgentStore(isolated)
   val config=AgentConfig(id="test-id",name="test",type="custom",apiKey="TEST-SECRET-ONLY",apiBase="https://example.test",protocol="responses",model="test-model",models=listOf(AgentModel("test-model",listOf("文本模型","图像理解"),32000,2048),AgentModel("other-model",listOf("文本模型"),64000,4096)),lastUsed=123456789L)
   val data=AgentData(config.id,listOf(config));store.save(data);check(store.load()==data)
   val legacyJson="""{"version":1,"selected":"legacy-id","configs":[{"id":"legacy-id","name":"旧配置","type":"deepseek","apiKey":"TEST-ONLY","apiBase":"https://example.test/v1","model":"legacy-model"}]}"""
   val decode=AgentStore::class.java.getDeclaredMethod("decode",String::class.java).apply{isAccessible=true}
   val legacy=decode.invoke(store,legacyJson) as AgentData
   check(legacy.configs.single().models.isEmpty()&&legacy.configs.single().model=="legacy-model"&&legacy.configs.single().lastUsed==0L)
   val legacyDraft=AgentEditorDraft(legacy.configs.single());check(legacyDraft.models.single().id=="legacy-model");check(legacyDraft.toConfig().model=="legacy-model")
   val draft=AgentEditorDraft(config);draft.name="edited";draft.models[0]=draft.models[0].copy(output="4096");val edited=draft.toConfig();check(edited.lastUsed==config.lastUsed&&edited.apiKey==config.apiKey&&edited.models[0].maxOutput==4096L&&edited.models.size==2)
   draft.models[0]=draft.models[0].copy(output="-1");check(runCatching{draft.toConfig()}.isFailure)
   draft.models[0]=draft.models[0].copy(output="2048");draft.models[1]=draft.models[1].copy(id="test-model");check(runCatching{draft.toConfig()}.isFailure)
   val password="test-password".toCharArray();val backup=store.exportBackup(data,password)
   check(!String(backup,Charsets.UTF_8).contains(config.apiKey));check(store.importBackup(backup,password)==data)
   check(runCatching{store.importBackup(backup,"wrong-password".toCharArray())}.isFailure)
   val tampered=backup.clone();val index=tampered.indexOf('c'.code.toByte());if(index>=0)tampered[index]='x'.code.toByte();check(runCatching{store.importBackup(tampered,password)}.isFailure)
   check(store.load()==data);isolated.getSharedPreferences("agent_v1",Context.MODE_PRIVATE).edit().clear().commit();password.fill('\u0000')
   base.deleteDatabase("test_isolated_calendar.db")
   val calendar=CalendarStore(isolated);val id=calendar.save(null,"test only",12345,false);check(calendar.list().single().title=="test only");calendar.save(id,"edited",12345,true,true);check(calendar.list().single().done);calendar.close()
   val reopened=CalendarStore(isolated);check(reopened.list().single().title=="edited");reopened.delete(id);check(reopened.list().isEmpty());reopened.close();base.deleteDatabase("test_isolated_calendar.db")
   val paletteColors=intArrayOf(android.graphics.Color.BLACK,android.graphics.Color.WHITE,android.graphics.Color.YELLOW,android.graphics.Color.RED,android.graphics.Color.BLUE,android.graphics.Color.GREEN)
   val deviceCodes=intArrayOf(0,1,2,3,5,6)
   paletteColors.forEachIndexed{index,color->check(EInkPalette.nearestIndex(color)==index);check(EInkPalette.deviceCode(color,5,6)==deviceCodes[index])}
   check(runCatching{EInkPalette.deviceCode(android.graphics.Color.BLUE,-1,6)}.isFailure)
   val source=android.graphics.Bitmap.createBitmap(2,1,android.graphics.Bitmap.Config.ARGB_8888);source.setPixel(0,0,android.graphics.Color.BLUE);source.setPixel(1,0,android.graphics.Color.GREEN);val converted=EInkPalette.convert(source);check(converted.getPixel(0,0)==android.graphics.Color.BLUE&&converted.getPixel(1,0)==android.graphics.Color.GREEN);converted.recycle();source.recycle()
   listOf(android.graphics.Color.rgb(255,180,180),android.graphics.Color.rgb(128,0,0)).forEach { color ->
    val image=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888);image.eraseColor(color)
    val dithered=EInkPalette.convert(image);val colors=mutableSetOf<Int>()
    for(y in 0 until 32)for(x in 0 until 32)colors.add(dithered.getPixel(x,y))
    check(colors.size>1 && colors.all{it in paletteColors});image.recycle();dithered.recycle()
   }
   val flat=android.graphics.Bitmap.createBitmap(32,32,android.graphics.Bitmap.Config.ARGB_8888);flat.eraseColor(android.graphics.Color.rgb(255,180,180))
   val vivid=EInkPalette.convert(flat,false);val vividColors=mutableSetOf<Int>();for(y in 0 until 32)for(x in 0 until 32)vividColors.add(vivid.getPixel(x,y));check(vividColors.size==1);flat.recycle();vivid.recycle()
   val analysis=AgentClient.parse("""{"title":"项目进展","summary":"会议总结","topics":["主题"],"agenda":[{"title":"项目安排","background":"讨论进展","discussion":["计划"],"conclusions":[],"open_questions":[]}],"suggestions":[{"title":"提交报告","time":"2026-11-10 15:00","has_time":true},{"title":"联系同事","time":"","has_time":false}]}""")
   check(analysis.meeting?.optJSONArray("agenda")?.length()==1)
   check(analysis.topics==listOf("主题")&&analysis.events.size==2&&analysis.events[0].startMillis!=null&&analysis.events[0].hasTime&&!analysis.events[1].hasTime)
   isolated.getSharedPreferences("ai_suggestions_v1",0).edit().clear().commit();val suggestionStore=SuggestionStore(isolated);suggestionStore.add("test-source",analysis.events);check(suggestionStore.list().size==2);val first=suggestionStore.list().first();suggestionStore.remove(first.id);check(suggestionStore.list().size==1);suggestionStore.remove(suggestionStore.list().first().id);suggestionStore.add("test-source",analysis.events);check(suggestionStore.list().isEmpty());isolated.getSharedPreferences("ai_suggestions_v1",0).edit().clear().commit()
   val invalidTime=AgentClient.parse("""{"summary":"test","events":[{"title":"test","time":"2026-02-30 15:00","has_time":true}]}""");check(invalidTime.events.single().startMillis==null&&invalidTime.events.single().hasTime)
   val file=java.io.File(base.filesDir,"recordings").listFiles()?.firstOrNull{it.extension=="ogg"}
   if(file!=null){val player=MediaPlayer();try{player.setVolume(0f,0f);player.setDataSource(file.absolutePath);player.prepare();check(player.duration>0);player.start();check(player.isPlaying);player.stop()}finally{player.release()}}
   result.putString("stream","\nSuggestion acceptance persistence and invalid date handling: PASS\nSix-color conversion and device codes: PASS\nAgent multi-model metadata, legacy migration, editor validation and encrypted backup: PASS\nLocal calendar create/edit/restart/delete: PASS\n"+(if(file!=null)"Synced Ogg MediaPlayer decode/play: PASS\n" else "No synced Ogg available; playback not tested\n"))
  }catch(t:Throwable){status=Activity.RESULT_CANCELED;result.putString("stream","\nFAIL: "+t.javaClass.simpleName+"\n")}
  finish(status,result)
 }
}
