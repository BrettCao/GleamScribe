package com.tianshu.miaoji;

import java.util.Objects;

/** Pure conflict decisions for a calendar pair; provider I/O is intentionally separate. */
final class CalendarReconciler {
 enum Decision { NONE, ACCEPT_EQUAL, UPDATE_APP, UPDATE_SYSTEM, DELETE_APP, DELETE_SYSTEM, CONFLICT }
 static final class Snapshot {
  final String title; final long start; final boolean deleted; final long verifiedModifiedAt;
  Snapshot(String title,long start,boolean deleted,long verifiedModifiedAt){this.title=title;this.start=start;this.deleted=deleted;this.verifiedModifiedAt=verifiedModifiedAt;}
  boolean sameContent(Snapshot other){if(other==null)return false;if(deleted&&other.deleted)return true;return deleted==other.deleted&&start==other.start&&Objects.equals(title,other.title);}
 }
 static Decision decide(Snapshot base,Snapshot app,Snapshot system){
  Objects.requireNonNull(base);Objects.requireNonNull(app);Objects.requireNonNull(system);
  boolean appChanged=!app.sameContent(base),systemChanged=!system.sameContent(base);
  if(!appChanged&&!systemChanged)return Decision.NONE;
  if(appChanged&&systemChanged){
   if(app.sameContent(system))return Decision.ACCEPT_EQUAL;
   if(app.verifiedModifiedAt<=0||system.verifiedModifiedAt<=0||app.verifiedModifiedAt==system.verifiedModifiedAt)return Decision.CONFLICT;
   if(app.verifiedModifiedAt>system.verifiedModifiedAt)return app.deleted?Decision.DELETE_SYSTEM:Decision.UPDATE_SYSTEM;
   return system.deleted?Decision.DELETE_APP:Decision.UPDATE_APP;
  }
  if(appChanged)return app.deleted?Decision.DELETE_SYSTEM:Decision.UPDATE_SYSTEM;
  return system.deleted?Decision.DELETE_APP:Decision.UPDATE_APP;
 }
}
