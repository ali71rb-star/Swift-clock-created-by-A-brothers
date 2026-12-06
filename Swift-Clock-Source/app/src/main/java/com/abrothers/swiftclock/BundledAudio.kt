package com.abrothers.swiftclock
import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
internal object BundledAudio {
    private fun hash(b:ByteArray)=MessageDigest.getInstance("SHA-256").digest(b)
    private val key by lazy{SecretKeySpec(hash("Swift Clock: A Brothers: audio vault v1".toByteArray()),"AES")}
    fun attach(c:Context,p:MediaPlayer,path:String){
        val name=hash(path.toByteArray()).joinToString(""){"%02x".format(it)}
        val raw=c.assets.open("vault/$name").use{it.readBytes()};val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,raw,0,12));cipher.updateAAD(path.toByteArray())
        val audio=cipher.doFinal(raw,12,raw.size-12)
        p.setDataSource(object:MediaDataSource(){override fun getSize()=audio.size.toLong();override fun close(){};override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{if(position<0||position>=audio.size)return -1;val n=minOf(size,audio.size-position.toInt());System.arraycopy(audio,position.toInt(),buffer,offset,n);return n}})
    }
}
