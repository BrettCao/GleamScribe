package com.tianshu.miaoji;

import java.util.function.BooleanSupplier;

/** Starts the next file only after a confirmed stop and a fresh cancellation check. */
final class RecordingRotation {
 interface Control {
  boolean stopAndConfirm()throws Exception;
  boolean startAndConfirm(BooleanSupplier stillAllowed)throws Exception;
 }
 static boolean run(BooleanSupplier stillAllowed,Control control)throws Exception{
  if(!stillAllowed.getAsBoolean())return false;
  if(!control.stopAndConfirm())return false;
  if(!stillAllowed.getAsBoolean())return false;
  return control.startAndConfirm(stillAllowed);
 }
}
