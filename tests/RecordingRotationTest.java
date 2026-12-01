package com.tianshu.miaoji;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class RecordingRotationTest {
 private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
 public static void main(String[] args)throws Exception{
  for(String mode:new String[]{"success","cancel-before","already-stopped","cancel-on-stop","cancel-before-write","failed-stop","failed-start"}){
   AtomicBoolean allowed=new AtomicBoolean(!mode.equals("cancel-before"));StringBuilder commands=new StringBuilder();
   RecordingRotation.Control control=new RecordingRotation.Control(){
    public boolean stopAndConfirm()throws Exception{
     if(mode.equals("already-stopped"))return false;
     commands.append("stop;");
     if(mode.equals("failed-stop"))throw new IOException("device did not confirm stop");
     if(mode.equals("cancel-on-stop"))allowed.set(false); // manual stop, config change, window end or disconnect
     return true;
    }
    public boolean startAndConfirm(BooleanSupplier guard)throws Exception{
     if(mode.equals("cancel-before-write"))allowed.set(false);
     if(!guard.getAsBoolean())return false;
     commands.append("start;");if(mode.equals("failed-start"))throw new IOException("device did not confirm start");return true;
    }
   };
   boolean success=false,failed=false;
   try{success=RecordingRotation.run(allowed::get,control);}catch(IOException expected){failed=true;}
   if(mode.equals("success"))check(success&&commands.toString().equals("stop;start;"),"confirmed stop precedes restart");
   else check(!success,"no false success: "+mode);
   if(mode.equals("cancel-before"))check(commands.length()==0,"cancelled before stop");
   if(mode.equals("cancel-on-stop")||mode.equals("cancel-before-write")||mode.equals("failed-stop"))check(commands.toString().equals("stop;"),"no restart after cancellation/stop failure");
   check(failed==mode.startsWith("failed-"),"failure propagated: "+mode);
  }
  System.out.println("Confirmed stop before restart, cancellation before/during rotation, guard before write and device stop/start failures: PASS");
 }
}
