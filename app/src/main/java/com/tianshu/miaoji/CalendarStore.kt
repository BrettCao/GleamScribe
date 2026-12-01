package com.tianshu.miaoji

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.UUID

data class CalendarEntry(val id:String,val title:String,val startMillis:Long,val isTodo:Boolean,val done:Boolean,val updatedMillis:Long)

class CalendarStore(context:Context):SQLiteOpenHelper(context,"calendar.db",null,1){
 override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE entries (id TEXT PRIMARY KEY NOT NULL, title TEXT NOT NULL, starts INTEGER NOT NULL, todo INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)")}
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){ }
 fun list():List<CalendarEntry>{val result=mutableListOf<CalendarEntry>();readableDatabase.query("entries",arrayOf("id","title","starts","todo","done","updated"),"deleted=0",null,null,null,"starts ASC").use { c->while(c.moveToNext())result.add(CalendarEntry(c.getString(0),c.getString(1),c.getLong(2),c.getInt(3)==1,c.getInt(4)==1,c.getLong(5))) };return result}
 fun save(id:String?,title:String,at:Long,todo:Boolean,done:Boolean=false):String { val key=id?:UUID.randomUUID().toString();val values=ContentValues().apply{put("id",key);put("title",title);put("starts",at);put("todo",if(todo)1 else 0);put("done",if(done)1 else 0);put("updated",System.currentTimeMillis());put("deleted",0)};writableDatabase.insertWithOnConflict("entries",null,values,SQLiteDatabase.CONFLICT_REPLACE);return key }
 fun delete(id:String){val values=ContentValues().apply{put("deleted",1);put("updated",System.currentTimeMillis())};writableDatabase.update("entries",values,"id=?",arrayOf(id))}
}
