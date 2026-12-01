package com.tianshu.miaoji

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Bundle
import android.security.NetworkSecurityPolicy
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** Explicitly invoked network test; never uses the user's session or Agent configuration. */
internal object AccountIntegrationCheck {
 fun run(base:Context):Pair<Int,Bundle>{
  val output=Bundle();var status=Activity.RESULT_OK
  val suffix=UUID.randomUUID().toString().replace("-","")
  val name=listOf(0,4).map{(0x4e00+suffix.substring(it,it+4).toInt(16)%20000).toChar()}.joinToString("")
  val password="ab1"+suffix.take(3)
  val prefix="http_test_"+suffix+"_"
  val isolated=object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=base.getSharedPreferences(prefix+name,mode)}
  var account:AccountClient?=null
  var registered=false
  try {
   check(NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"))
   check(!NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("example.com"))
   val settings=ServiceSettingsStore(isolated)
   val local="http://127.0.0.1:8080"
   val otherServer="https://notes.example.com"
   val key="synthetic-volc-key"
   check(settings.load()==ServiceSettings("",false))
   check(runCatching{settings.save("http://example.com",key,false)}.isFailure)
   check(runCatching{settings.save("https://notes.example.com/path/..",key,false)}.isFailure)
   check(runCatching{settings.save("https://@notes.example.com",key,false)}.isFailure)
   check(settings.save(" $local/ ",key,false)==ServiceSettings(local,true))
   check(ServiceSettingsStore(isolated).volcApiKey(local)==key)
   check(isolated.getSharedPreferences("service_settings_v1",Context.MODE_PRIVATE).all.values.none{it.toString().contains(key)})
   check(settings.save(otherServer,"",false)==ServiceSettings(otherServer,false))
   check(runCatching{settings.volcApiKey(local)}.isFailure)
   settings.save(local,"",false)
   account=AccountClient(isolated)
   check(AccountClient.validNewPassword(password)&&password.length==6)
   check(!AccountClient.validNewPassword("abcde")&&!AccountClient.validNewPassword("abcdef")&&!AccountClient.validNewPassword("123456"))
   check(name.length==2&&AccountClient.validNewUsername(name))
   check(AccountClient.validNewUsername("示例")&&AccountClient.validNewUsername("示例User_01")&&AccountClient.validNewUsername("𠮷".repeat(64)))
   check(!AccountClient.validNewUsername("天")&&!AccountClient.validNewUsername("用 户")&&!AccountClient.validNewUsername("用户🙂")&&!AccountClient.validNewUsername("𠮷".repeat(65)))
   check(account.user==null)
   account.authenticate(name,password,true);registered=true
   check(account.user?.username==name)
   val avatar=account.user!!.avatarSeed
   check(avatar==AvatarIdentity.encode(AvatarIdentity.guestSeed(isolated)))
   account.setGender("male");check(account.user?.gender=="male")
   account.setBirthday("2000-02-29");account.setRegion("中国香港")
   check(account.user?.birthday=="2000-02-29"&&account.user?.region=="中国香港"&&account.user?.gender=="male")
   val agents=JSONObject().put("version",1).put("selected",JSONObject.NULL).put("configs",JSONArray())
   account.uploadAgents(agents)
   val document=account.readConfig();check(document.getLong("revision")==1L)
   check(document.getJSONObject("data").getJSONObject("agents").getInt("version")==1)
   val automation=RecordingAutomation(true,RecordingWindow(true,listOf(RecordingPeriod(540,720),RecordingPeriod(840,1080),RecordingPeriod(1320,420))),15)
   account.uploadRecordingConfig(account.user!!.id,automation)
   val config=account.recordingConfig(account.user!!.id)
   check(RecordingAutomation.parse(config.getJSONObject("recordingAutomation"))==automation)
   check(config.getJSONObject("agents").getInt("version")==1)
   check(runCatching{account!!.uploadRecordingConfig("different-owner",automation)}.isFailure)
   val saved=isolated.getSharedPreferences("backend_session_v1",Context.MODE_PRIVATE).all.values.single().toString()
   check(saved.isNotEmpty()&&!saved.contains(name)&&!saved.contains(password)&&!saved.contains("accessToken"))
   check(AccountClient(isolated,otherServer).user==null)
   account=AccountClient(isolated)
   check(account.user?.username==name)
   account.reload();check(account.user?.gender=="male")
   check(account.user?.avatarSeed==avatar)
   check(account.user?.birthday=="2000-02-29"&&account.user?.region=="中国香港")
   account.logout();check(account.user==null)
   check(AccountClient(isolated).user==null)
   account.authenticate(name,password,false)
   check(account.user?.avatarSeed==avatar)
   val otherDevice=AccountClient(object:ContextWrapper(base){override fun getSharedPreferences(name:String,mode:Int):SharedPreferences=base.getSharedPreferences(prefix+"second_device_"+name,mode)},local)
   otherDevice.authenticate(name,password,false)
   check(otherDevice.user?.avatarSeed==avatar&&AvatarIdentity.accountSeed(otherDevice.user!!)==AvatarIdentity.accountSeed(account.user!!))
   check(RecordingAutomation.parse(otherDevice.recordingConfig(otherDevice.user!!.id).getJSONObject("recordingAutomation"))==automation)
   otherDevice.logout()
   base.getSharedPreferences(prefix+"second_device_backend_session_v1",Context.MODE_PRIVATE).edit().clear().commit()
   base.getSharedPreferences(prefix+"second_device_guest_avatar_v1",Context.MODE_PRIVATE).edit().clear().commit()
   check(account.user?.gender=="male")
   check(account.user?.birthday=="2000-02-29"&&account.user?.region=="中国香港")
   account.setBirthday("");account.setRegion("");check(account.user?.birthday==""&&account.user?.region=="")
   account.deleteAccount(password);registered=false
   check(account.user==null&&AccountClient(isolated).user==null)
   output.putString("stream","\nChinese account, fixed avatar, multi-range/overnight recording schedule cloud round trip and second-device restore, Agent config preservation, owner check, Keystore persistence and disposable account cleanup: PASS\n")
  }catch(error:Throwable){status=Activity.RESULT_CANCELED;output.putString("stream","\nAccount HTTP integration FAIL: ${error.javaClass.simpleName}: ${error.message}\n")}
  finally {
   if(registered)runCatching{val cleanup=account?:AccountClient(isolated);cleanup.authenticate(name,password,false);cleanup.deleteAccount(password)}.onFailure{status=Activity.RESULT_CANCELED;output.putString("cleanup","Temporary test account needs cleanup: $name")}
   isolated.getSharedPreferences("backend_session_v1",Context.MODE_PRIVATE).edit().clear().commit()
   isolated.getSharedPreferences("service_settings_v1",Context.MODE_PRIVATE).edit().clear().commit()
  }
  return status to output
 }
}
