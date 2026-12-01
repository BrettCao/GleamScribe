package com.tianshu.miaoji

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom

/** Version 1 identicon identity. The server persists this seed at registration. */
internal object AvatarIdentity {
 fun guestSeed(context:Context):Long {
  val prefs=context.getSharedPreferences("guest_avatar_v1",0)
  return prefs.getLong("seed",0L).takeIf{it!=0L}?:SecureRandom().nextLong().let{if(it==0L)1L else it}.also{prefs.edit().putLong("seed",it).commit()}
 }
 fun encode(seed:Long)=java.lang.Long.toUnsignedString(seed,16).padStart(16,'0')
 fun accountSeed(user:AccountUser):Long {
  if(user.avatarSeed.matches(Regex("[0-9a-fA-F]{16}")))return java.lang.Long.parseUnsignedLong(user.avatarSeed,16)
  // Legacy cached sessions remain stable until the profile is refreshed.
  val bytes=MessageDigest.getInstance("SHA-256").digest(user.id.toByteArray(Charsets.UTF_8))
  return java.nio.ByteBuffer.wrap(bytes).long
 }
}
