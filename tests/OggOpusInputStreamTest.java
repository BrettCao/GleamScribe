import com.tianshu.miaoji.OggOpusInputStream;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;

public class OggOpusInputStreamTest {
    private static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    private static void set32(byte[] bytes, int offset, int value) {
        for (int i=0;i<4;i++) bytes[offset+i]=(byte)(value >>> (i*8));
    }
    // Independent bitwise checksum, deliberately different from production's table.
    private static int crc(byte[] bytes) {
        int value=0;
        for(byte b:bytes){value^=(b&255)<<24;for(int bit=0;bit<8;bit++)value=(value<<1)^(value<0?0x04c11db7:0);}
        return value;
    }
    private static byte[] page(int sequence,byte[] body,boolean missing) {
        int segments=body.length/255+1;
        byte[] bytes=new byte[27+segments+body.length];
        System.arraycopy("OggS".getBytes(),0,bytes,0,4);bytes[5]=(byte)(sequence==0?2:0);
        set32(bytes,14,123);set32(bytes,18,sequence);bytes[26]=(byte)segments;
        for(int i=0;i<segments;i++)bytes[27+i]=(byte)Math.min(255,body.length-i*255);
        System.arraycopy(body,0,bytes,27+segments,body.length);
        if(!missing)set32(bytes,22,crc(bytes));
        return bytes;
    }
    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] part:parts)out.write(part);return out.toByteArray();
    }
    private static byte[] normalize(byte[] bytes,int readSize) throws IOException {
        try(OggOpusInputStream input=new OggOpusInputStream(new ByteArrayInputStream(bytes))){
            check(input.getChannels()==1);
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[readSize];int n;
            while((n=input.read(buffer))>=0){check(n>0);out.write(buffer,0,n);}check(input.read()==-1);return out.toByteArray();
        }
    }
    private static void rejects(byte[] bytes) throws IOException {
        try{normalize(bytes,512);throw new AssertionError("Invalid audio accepted");}catch(IOException expected){}
    }
    public static void main(String[] args) throws Exception {
        byte[] head=new byte[19];System.arraycopy("OpusHead".getBytes(),0,head,0,8);head[8]=1;head[9]=1;set32(head,12,16000);
        byte[] tags=new byte[4196];System.arraycopy("OpusTags".getBytes(),0,tags,0,8);
        byte[] audio=new byte[]{(byte)0xf8,(byte)0xff,(byte)0xfe};
        byte[] h=page(0,head,false),t=page(1,tags,false),a=page(2,audio,false);
        byte[] valid=join(h,t,a),missing=join(h,page(1,tags,true),a),unchanged=missing.clone();
        for(int block:new int[]{1,3,512,6400,32768}){
            check(Arrays.equals(valid,normalize(valid,block)));
            check(Arrays.equals(valid,normalize(missing,block)));
        }
        check(Arrays.equals(missing,unchanged));
        byte[] corrupted=valid.clone();corrupted[corrupted.length-1]^=1;rejects(corrupted);
        byte[] badTags=valid.clone();badTags[h.length+22]^=1;rejects(badTags);
        rejects(join(h,t,page(2,audio,true)));
        rejects(join(h,t,page(4,audio,false)));
        rejects(Arrays.copyOf(valid,valid.length-1));rejects(new byte[0]);rejects(Arrays.copyOf(h,20));
        head[9]=3;rejects(page(0,head,false));
        System.out.println("PASS: zero OpusTags CRC repaired; valid audio unchanged; corruption, truncation, sequence and channel errors rejected; arbitrary read boundaries supported.");
        if(args.length==2){try(OggOpusInputStream input=new OggOpusInputStream(Files.newInputStream(Path.of(args[0])));OutputStream out=Files.newOutputStream(Path.of(args[1]))){input.transferTo(out);}System.out.println("Captured sample normalized with production code.");}
    }
}
