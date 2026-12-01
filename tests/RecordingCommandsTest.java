package com.tianshu.miaoji;

public final class RecordingCommandsTest {
 private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
 public static void main(String[] args){
  RecordingCommands queue=new RecordingCommands();
  RecordingCommands.Request start=queue.offer(1,true),stop=queue.offer(1,false);
  check(!queue.claim(start,1),"latest stop supersedes waiting start");
  check(queue.next(1)==stop&&!stop.start,"download loop sees stop without waiting for executor backlog");
  check(queue.claim(stop,1),"download loop claims stop");
  check(!queue.claim(stop,1),"executor fallback cannot run the same stop twice");
  check(!queue.hasPending(1),"completion releases busy state");
  long before=queue.revision();queue.offer(1,false);
  check(queue.revision()!=before,"manual stop cancels an in-flight segment restart");
  queue.clear();check(queue.next(1)==null,"disconnect clears old commands");
  RecordingCommands.Request next=queue.offer(2,true);
  check(!queue.claim(stop,2)&&queue.next(2)==next,"old device callback cannot consume new command");
  check(!queue.claim(next,1)&&queue.hasPending(2),"old worker cannot claim new device command");
  check(queue.claim(next,2)&&next.start,"new connection executes its own intent");
  queue.offer(2,true);check(queue.next(3)==null,"stale disconnected command never carries over");
  System.out.println("Manual stop supersedes queued start, download-loop priority, exactly-once claim, split cancellation and device-session isolation: PASS");
 }
}
