package spireledger.stats;
import com.google.gson.*;
import static spireledger.stats.Json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Dedicated reference population. No joins with personal records. */
public final class TraceArchive {
    public static final Path FILE=Paths.get("runs","2_IRONCLAD","Greedy5M-p00.run");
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
    public static Stats.Index read(Path path)throws IOException{
        Stats.Index index=new Stats.Index();index.ai=true;
        Set<String> ids=new HashSet<>();
        Map<String,String> names=new HashMap<>();JsonParser parser=new JsonParser();
        for(int part=0;part<10;part++){
        Path chunk=path.resolveSibling("Greedy5M-p0"+part+".run");
        if(!Files.isRegularFile(chunk,LinkOption.NOFOLLOW_LINKS)||Files.size(chunk)>16777216)
            throw new IOException("Invalid reference chunk");
        String payload=Json.str(Stats.readNative(chunk),"spire_ledger_ai");
        if(payload.isEmpty())throw new IOException("Empty reference chunk");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(
                new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(payload)),65536),StandardCharsets.UTF_8))){
            String line;
            while((line=in.readLine())!=null){
                if(line.length()>131072||index.nativeFiles>=100000)throw new IOException("Invalid trace limits");
                JsonObject data=parser.parse(line).getAsJsonObject();
                String id=Json.str(data,"play_id");
                if(!id.startsWith("AI-")||!ids.add(id)||!"IRONCLAD".equals(Json.str(data,"character_chosen")))
                    throw new IOException("Bad trace identity");
                Run r=Native.read(data,"2_IRONCLAD",id,names);
                Integer size=Json.integer(data,"ai_last_deck_size");
                if(size==null||size<1)throw new IOException("Missing deck size");
                r.deckSize=Fact.amount(size,"last decision");
                index.runs.add(r);index.nativeFiles++;
            }
        }
        if(ids.size()!=(part+1)*10000)throw new IOException("Invalid part size");
        }
        if(ids.size()!=100000)throw new IOException("Incomplete reference set");
        return index;
    }
}
