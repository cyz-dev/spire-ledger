package spireledger.stats;
import com.google.gson.*;
import static spireledger.stats.Json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Dedicated reference population read offline from tools/greedy5m projections. No joins with personal records. */
public final class TraceArchive {
    private TraceArchive(){}
    // A reward usually offers only three cards. Keep encounter order without retaining millions of hash tables.
    static final class Offers extends AbstractSet<String>{
        private final String[] ids;
        Offers(Set<String> unique,Map<String,String> names){
            ids=unique.toArray(new String[unique.size()]);
            for(int i=0;i<ids.length;i++)ids[i]=names.computeIfAbsent(ids[i],s->s);
        }
        public int size(){return ids.length;}
        public Iterator<String> iterator(){return Arrays.asList(ids).iterator();}
        public boolean contains(Object id){for(String s:ids)if(s.equals(id))return true;return false;}
        public Object[] toArray(){return ids.clone();}
    }
    // Grid names recur across many runs. Share them only for this import.
    static Fact<List<Run.Campfire>> fires(JsonObject data,Map<String,String> names){
        List<Run.Campfire> out=new ArrayList<>();
        for(JsonElement e:arr(data,"campfire_choices")){
            JsonObject c=e.getAsJsonObject();
            if(!isArray(c,"ai_options"))return Fact.missing("no trace options");
            List<String> options=strings(arr(c,"ai_options"));
            String key=str(c,"key"),target=str(c,"data");
            int act=integer(c,"ai_act"),floor=integer(c,"floor"),pool=integer(c,"ai_pool");
            List<String> grid=strings(arr(c,"ai_grid"));
            for(int i=0;i<grid.size();i++)grid.set(i,names.computeIfAbsent(grid.get(i),s->s));
            boolean smith="SMITH".equals(key),forced=act==3&&"RECALL".equals(key)&&integer(data,"floor_reached")>52;
            if(act<1||act>4||pool<0||!options.contains(key)||(smith&&!grid.contains(target)))
                throw new IllegalArgumentException("Bad trace rest site");
            out.add(new Run.Campfire(act,floor,key,target,grid,pool,options.contains("REST"),options.contains("SMITH"),
                options.contains("RECALL"),options.contains("PURGE"),options.contains("LIFT"),options.contains("DIG"),smith,forced));
        }
        return Fact.of(out,"trace");
    }
    // The native wrapper is not evidence for events or relics inside a trace.
    static Fact<Map<String,Integer>> removals(JsonObject data){
        Map<String,Integer> counts=new LinkedHashMap<>();
        if(isArray(data,"items_purged"))counts.put("shop",arr(data,"items_purged").size());
        if(isArray(data,"campfire_choices")){
            int n=0;boolean known=true;
            for(JsonElement e:arr(data,"campfire_choices")){
                if(!e.isJsonObject()){known=false;break;}
                JsonObject c=e.getAsJsonObject();
                if("PURGE".equals(str(c,"key"))){if(str(c,"data").isEmpty()){known=false;break;}n++;}
            }
            if(known)counts.put("campfire",n);
        }
        readCount(data,counts,"ai_event_removals","event");
        readCount(data,counts,"ai_neow_removals","neow");
        readCount(data,counts,"ai_cage_removals","empty_cage");
        if(counts.size()==5){int sum=0;for(int n:counts.values())sum+=n;counts.put("total",sum);}
        return counts.isEmpty()?Fact.missing("trace"):Fact.of(counts,"trace");
    }
    static void readCount(JsonObject data,Map<String,Integer> out,String key,String source){
        Double n=number(data,key);
        if(n!=null&&n>=0&&n<=Integer.MAX_VALUE/5&&n==Math.rint(n))out.put(source,n.intValue());
    }
    static void completeAct(Run r){
        // Greedy5M omits most damage_taken entries. Floor 53+ is already in Act 4 on the A20 route.
        if(r.ascension.or(-1)==20&&r.floorReached.or(0)>52)r.act3=Fact.of(true,"trace_act4");
    }
    /** The projection parts of a directory (p00.jsonl.gz ...) in name order, one gzip JSON line per game. */
    static List<Path> parts(Path dir)throws IOException{
        List<Path> out=new ArrayList<>();
        try(DirectoryStream<Path> files=Files.newDirectoryStream(dir,"p*.jsonl.gz")){for(Path f:files)if(Files.isRegularFile(f,LinkOption.NOFOLLOW_LINKS))out.add(f);}
        Collections.sort(out);if(out.isEmpty())throw new IOException("No projection parts in "+dir);return out;
    }
    static int scan(Path dir,java.util.function.Consumer<Run> accept,java.util.function.IntConsumer progress)throws IOException{
        Set<String> ids=new HashSet<>();
        Map<String,String> names=new HashMap<>();JsonParser parser=new JsonParser();
        for(Path part:parts(dir)){
            int before=ids.size();
            try(BufferedReader in=new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(part),65536),StandardCharsets.UTF_8))){
                String line;
                while((line=in.readLine())!=null){
                    if((ids.size()&4095)==0)progress.accept(ids.size());
                    if(line.length()>131072)throw new IOException("Trace line too long in "+part.getFileName());
                    JsonObject data=parser.parse(line).getAsJsonObject();
                    String id=Json.str(data,"play_id");
                    if(!id.startsWith("AI-")||!ids.add(id)||!"IRONCLAD".equals(Json.str(data,"character_chosen")))
                        throw new IOException("Bad trace identity "+id+" in "+part.getFileName());
                    Run r=Native.read(data,"2_IRONCLAD",id,names);
                    Integer size=Json.integer(data,"ai_last_deck_size");
                    if(size==null||size<1)throw new IOException("Missing deck size for "+id);
                    completeAct(r);
                    r.deckSize=Fact.amount(size,"last decision");
                    accept.accept(r);
                }
            }
            if(ids.size()==before)throw new IOException("Empty projection part "+part.getFileName());
        }
        progress.accept(ids.size());return ids.size();
    }
}
