package com.grandeur5w.performance;
import java.io.*;import java.util.UUID;import android.content.Context;import android.os.SystemClock;import org.json.JSONObject;
/** Optional bounded diagnostics; reaching the log budget never stops the screen. */
final class LiveLog {
    private FileOutputStream output;private final File file;private long bytes,seq;private String error="";
    LiveLog(Context context){
        File candidate=new File(context.getFilesDir(),"performance-"+UUID.randomUUID()+".jsonl");file=candidate;
        try{long total=0;File[] files=context.getFilesDir().listFiles();if(files!=null)for(File f:files)if(f.getName().matches("performance-[a-f0-9-]{36}\\.jsonl"))total+=f.length();
            if(total>2*1024*1024-262144)throw new IOException("diagnostic budget");output=new FileOutputStream(candidate,false);
        }catch(Exception e){error=e.getClass().getSimpleName();}
    }
    synchronized void event(String type,JSONObject data){
        if(output==null||bytes>250000)return;
        try{data.put("event",type);data.put("seq",++seq);data.put("elapsed_ns",SystemClock.elapsedRealtimeNanos());byte[] block=(data.toString()+"\n").getBytes("UTF-8");if(bytes+block.length>258048)return;output.write(block);bytes+=block.length;}
        catch(Exception e){error=e.getClass().getSimpleName();try{output.close();}catch(Exception ignored){}output=null;}
    }
    synchronized void close(){if(output!=null)try{output.flush();output.getFD().sync();output.close();}catch(Exception e){error=e.getClass().getSimpleName();}finally{output=null;}}
    static File export(Context context)throws Exception{
        File parent=context.getExternalFilesDir(null);if(parent==null||!parent.isDirectory())throw new IOException("앱 외부폴더 없음");
        File dir=new File(parent,"N_PERFORMANCE_"+UUID.randomUUID());if(!dir.mkdir())throw new IOException("새 폴더 생성 실패");
        File[] all=context.getFilesDir().listFiles();int count=0;long total=0;
        if(all!=null)for(File f:all)if(f.isFile()&&f.getCanonicalFile().getParentFile().equals(context.getFilesDir().getCanonicalFile())&&f.getName().matches("performance-[a-f0-9-]{36}\\.jsonl")){
            if(f.length()>262144||total+f.length()>2*1024*1024+262144)throw new IOException("진단 복사 한도");
            String before=FileDigest.hash(f);long size=f.length();File out=new File(dir,f.getName());FileInputStream in=new FileInputStream(f);FileOutputStream dest=new FileOutputStream(out);
            try{byte[] b=new byte[8192];int n;long copied=0;while((n=in.read(b))!=-1){copied+=n;if(copied>size)throw new IOException("닫히지 않은 로그");dest.write(b,0,n);}dest.flush();dest.getFD().sync();}finally{in.close();dest.close();}
            if(size!=f.length()||size!=out.length()||!before.equals(FileDigest.hash(f))||!before.equals(FileDigest.hash(out)))throw new IOException("로그 재해시 불일치");
            JSONObject receipt=new JSONObject();receipt.put("file",f.getName());receipt.put("bytes",size);receipt.put("sha256",before);FileOutputStream r=new FileOutputStream(new File(dir,f.getName()+".sha256.json"));try{r.write((receipt.toString()+"\n").getBytes("UTF-8"));}finally{r.close();}total+=size;count++;
        }
        count+=AutoSportLog.export(context,dir);count+=ModeTrace.export(context,dir);count+=ThrottleTrace.export(context,dir);
        if(count==0)throw new IOException("복사할 진단 없음");return dir;
    }
}
