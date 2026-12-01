package com.tianshu.miaoji;

/** Latest user intent, claimed once by the single BLE worker or its download loop. */
final class RecordingCommands {
 static final class Request {
  final long epoch,revision;final boolean start;
  Request(long epoch,long revision,boolean start){this.epoch=epoch;this.revision=revision;this.start=start;}
 }
 private Request pending;
 private long revision;
 synchronized Request offer(long epoch,boolean start){pending=new Request(epoch,++revision,start);return pending;}
 synchronized boolean claim(Request request,long epoch){if(request==null||request.epoch!=epoch||pending!=request)return false;pending=null;return true;}
 synchronized Request next(long epoch){if(pending!=null&&pending.epoch!=epoch)pending=null;return pending;}
 synchronized boolean hasPending(long epoch){return pending!=null&&pending.epoch==epoch;}
 synchronized long revision(){return revision;}
 synchronized void clear(){pending=null;revision++;}
}
