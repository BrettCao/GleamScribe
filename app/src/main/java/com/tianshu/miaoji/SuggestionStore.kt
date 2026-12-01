package com.tianshu.miaoji

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Suggestion(val id:String,val source:String,val title:String,val time:Long?,val hasTime:Boolean)
class SuggestionStore(context:Context){
 companion object { private val storeLock=Any() }
 private val prefs=context.getSharedPreferences("ai_suggestions_v1",0)
 fun list():List<Suggestion>{val a=runCatching{JSONArray(prefs.getString("items","[]"))}.getOrDefault(JSONArray());return (0 until a.length()).mapNotNull{val o=a.optJSONObject(it)?:return@mapNotNull null;Suggestion(o.optString("id"),o.optString("source"),o.optString("title"),if(o.isNull("time"))null else o.optLong("time"),o.optBoolean("hasTime"))}.filter{it.id.isNotBlank()&&it.title.isNotBlank()}}
 private fun acceptedKey(source:String,title:String)=java.security.MessageDigest.getInstance("SHA-256").digest((source+"\u0000"+title.trim()).toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
 private fun save(items:List<Suggestion>){val a=JSONArray();items.forEach{a.put(JSONObject().put("id",it.id).put("source",it.source).put("title",it.title).put("time",it.time?:JSONObject.NULL).put("hasTime",it.hasTime))};check(prefs.edit().putString("items",a.toString()).commit())}
 fun add(source:String,events:List<ProposedEvent>)=synchronized(storeLock){val items=list().toMutableList();events.forEach{e->if(!prefs.getStringSet("accepted",emptySet()).orEmpty().contains(acceptedKey(source,e.title))&&items.none{it.source==source&&it.title==e.title})items.add(Suggestion(UUID.randomUUID().toString(),source,e.title,e.startMillis,e.hasTime))};save(items)}
 fun remove(id:String)=synchronized(storeLock){val items=list();val item=items.firstOrNull{it.id==id}?:return@synchronized;val accepted=prefs.getStringSet("accepted",emptySet()).orEmpty().toMutableSet();accepted.add(acceptedKey(item.source,item.title));check(prefs.edit().putStringSet("accepted",accepted).commit());save(items.filterNot{it.id==id})}
}
