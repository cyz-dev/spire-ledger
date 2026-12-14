package spireledger;

import com.google.gson.Gson;
import spireledger.stats.TraceReport;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Arrays;

/** Local, disposable AI aggregates only. Failure to read or write a cache never hides source data. */
final class TraceCache {
    static final String NAME="greedy5m-summary-v1.cache";
    private static final int MAX=32*1024*1024;
    private static final Gson GSON=new Gson();
    private static byte[] digest(String key,byte[] bytes,int start){
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            hash.update(key.getBytes(StandardCharsets.UTF_8));
            hash.update(bytes,start,bytes.length-start);return hash.digest();
        }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static TraceReport read(Path file,String key){
        try{
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>MAX)return null;
            byte[] bytes=Files.readAllBytes(file);
            if(bytes.length<=32||!MessageDigest.isEqual(Arrays.copyOf(bytes,32),digest(key,bytes,32)))return null;
            TraceReport report=GSON.fromJson(new String(bytes,32,bytes.length-32,StandardCharsets.UTF_8),TraceReport.class);
            return report!=null&&report.valid()?report:null;
        }catch(IOException|RuntimeException e){return null;}
    }
    static boolean write(Path file,String key,TraceReport report){
        Path tmp=null;
        try{
            if(!report.valid()||Files.isSymbolicLink(file))return false;
            byte[] bytes=GSON.toJson(report).getBytes(StandardCharsets.UTF_8);
            if(bytes.length+32>MAX||Thread.currentThread().isInterrupted())return false;
            Files.createDirectories(file.getParent());
            tmp=Files.createTempFile(file.getParent(),"trace-",".tmp");
            try(OutputStream out=Files.newOutputStream(tmp)){out.write(digest(key,bytes,0));out.write(bytes);}
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);return true;
        }catch(IOException|RuntimeException e){return false;}
        finally{if(tmp!=null)try{Files.deleteIfExists(tmp);}catch(IOException ignored){}}
    }
    private TraceCache(){}
}
