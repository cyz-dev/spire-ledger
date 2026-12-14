package spireledger.stats;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.concurrent.*;

/**
 * Summaries of the homogeneous Greedy5M Ironclad sample, computed offline by main() from tools/greedy5m projections and read by
 * the game from ~/.spire-ledger/reference. No player data.
 */
public final class TraceReport {
    public static final String VERSION="trace-report-3",FORMAT="spire-ledger-reference/1",NAME="greedy5m-summary.json";
    static final long MAX_BYTES=64L*1024*1024;
    public static final class Incompatible extends RuntimeException {Incompatible(String why){super(why);}}
    // Written by main() and checked by read(): a summary from other statistics definitions is refused, never shown.
    String format,trace,metrics,standardized,source;int games;List<String> colorless;
    private final Map<String,Slice> slices=new LinkedHashMap<>();
    private static final class Slice {
        Map<String,Metric> metrics,redScreens;
        Map<Integer,Standardized.Act> cards,redCards,boss;
        Standardized.Act neow;
    }
    public static final class View {
        public final Map<String,Metric> metrics=new LinkedHashMap<>();
        public final Map<Integer,Standardized.Act> cards,boss;
        public final Standardized.Act neow;
        public final int count;
        View(Slice s,Stats.Filter f){
            cards=f.excludeColorless?s.redCards:s.cards;boss=s.boss;neow=s.neow;
            for(Metric m:s.metrics.values()){
                if(f.excludeColorless&&reward(m.key))continue;
                metrics.put(m.key,m.forFilter(f));
            }
            if(f.excludeColorless)for(Metric m:s.redScreens.values())metrics.put(m.key,m.forFilter(f));
            count=(int)metrics.get("runs").numerator;
        }
        private static boolean reward(String k){
            return k.startsWith("pick:")||k.startsWith("skip:")||k.startsWith("bowl:")||k.startsWith("reward:")
                ||k.startsWith("reward_source:")||k.equals("reward_automation_excluded")||k.equals("coverage:reward");
        }
    }
    static String key(Stats.Filter f){return (f.heart?"heart-":"act3-")+f.result;}
    public View view(Stats.Filter f){
        // Other selectors are constant within the verified projection. Keep the generic empty-selection path.
        if((!f.character.isEmpty()&&!"IRONCLAD".equals(f.character))||f.ascension>=0&&f.ascension!=20||
            f.slOnly||f.days!=0||f.from!=0||f.to<0||!("all".equals(f.source)||Fact.NATIVE.equals(f.source))||!"all".equals(f.seed))return null;
        return new View(slices.get(key(f)),f);
    }
    public int games(){return games;}
    /** Dataset, parts and attribution, for headers and export metadata. */
    public String source(){return source;}
    public static Path file(){return Paths.get(System.getProperty("user.home"),".spire-ledger","reference",NAME);}
    public static TraceReport read(Path file)throws IOException{
        if(Files.isSymbolicLink(file)||Files.size(file)>MAX_BYTES)throw new IOException("Reference summary is not a plain file under 64 MB: "+file);
        TraceReport r;
        try(Reader in=Files.newBufferedReader(file,StandardCharsets.UTF_8)){r=new Gson().fromJson(in,TraceReport.class);}
        catch(RuntimeException e){throw new IOException("Unreadable reference summary: "+file);}
        if(r==null||!FORMAT.equals(r.format)||!VERSION.equals(r.trace)||!Metrics.VERSION.equals(r.metrics)||!Standardized.VERSION.equals(r.standardized))
            throw new IOException("Reference summary was built for other statistics definitions; rebuild it with tools/greedy5m");
        if(!r.valid())throw new IOException("Invalid reference summary: "+file);
        return r;
    }
    public boolean valid(){
        if(slices.size()!=6||games<=0||source==null)return false;
        for(String basis:Arrays.asList("heart-","act3-")){
            int sum=0;
            for(String result:Arrays.asList("all","win","loss")){
                Slice s=slices.get(basis+result);
                if(s==null||s.metrics==null||s.redScreens==null||s.cards==null||s.redCards==null||s.boss==null||s.neow==null)return false;
                Metric runs=s.metrics.get("runs"),deck=s.metrics.get("deck_size");
                if(runs==null||deck==null||runs.numerator!=deck.denominator||runs.numerator<0||runs.numerator>games)return false;
                if(result.equals("all")){if(runs.numerator!=games)return false;}else sum+=(int)runs.numerator;
            }
            if(sum!=games)return false;
        }
        return true;
    }
    static final class Batch {
        final Stats.Filter f=new Stats.Filter();
        final List<Run> runs=new ArrayList<>(),redRuns=new ArrayList<>();
        final Metrics main=new Metrics(runs,f),red=new Metrics(redRuns,f);
        final Metrics.CampfireAgg fires=new Metrics.CampfireAgg();
        final Map<Integer,Standardized.Fit> cards=new TreeMap<>(),redCards=new TreeMap<>(),boss=new TreeMap<>();
        final Standardized.Fit neow=new Standardized.Fit();
        Batch(boolean heart,String result){f.slot=2;f.heart=heart;f.result=result;}
        void add(Run r,Run filtered){
            if(Stats.reason(r,f,0)==null){runs.add(r);redRuns.add(filtered);}
        }
        boolean shareChoices(){return !f.heart&&"all".equals(f.result);}
        void flush(){
            main.runLevel();main.neow();main.screens();main.combats();main.counts();main.countsByAct();main.addFires(fires);
            if(!shareChoices()){
                red.screens();
                Standardized.addCards(cards,runs);Standardized.addCards(redCards,redRuns);
                Standardized.addBoss(boss,runs);Standardized.addNeow(neow,runs);
            }
            runs.clear();redRuns.clear();
        }
        Slice finish(){
            main.finishFires(fires);
            Slice s=new Slice();s.metrics=main.finish();
            if(shareChoices())return s;
            s.redScreens=red.finish();
            s.cards=Standardized.fitEach(cards);s.redCards=Standardized.fitEach(redCards);
            s.boss=Standardized.fitEach(boss);s.neow=neow.finish();return s;
        }
    }
    static final class Builder {
        final Set<String> colors;
        final List<Batch> batches=new ArrayList<>();
        int count;
        final ExecutorService workers;
        Builder(Set<String> colors,ExecutorService workers){
            this.workers=workers;
            this.colors=colors;
            for(boolean heart:new boolean[]{true,false})for(String result:new String[]{"all","win","loss"})batches.add(new Batch(heart,result));
        }
        void add(Run r){
            // If a future projection has heterogeneous filters or partial coverage, use the ordinary index.
            if(!"IRONCLAD".equals(r.character.or(""))||r.ascension.or(-1)!=20||r.time.known()||!r.combats.known()
                ||r.sl||r.seeded.known()||Stats.reason(r,batches.get(0).f,0)!=null||Stats.win(r,true)==null||Stats.win(r,false)==null)
                throw new Incompatible(r.id);
            Run filtered=Stats.withoutColorless(r,colors);
            for(Batch b:batches)b.add(r,filtered);
            if(++count%512==0)flush();
        }
        static <T> T await(Future<T> job){
            try{return job.get();}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new CancellationException();}
            catch(ExecutionException e){throw new IllegalStateException(e.getCause());}
        }
        void flush(){
            // One writer per slice. Do not read the next batch until all workers have released these runs.
            List<Future<?>> jobs=new ArrayList<>();
            for(Batch b:batches)jobs.add(workers.submit(b::flush));
            for(Future<?> job:jobs)await(job);
        }
        TraceReport finish(){
            if(count==0||count%512!=0)flush();
            TraceReport report=new TraceReport();
            Map<String,Future<Slice>> jobs=new LinkedHashMap<>();
            for(Batch b:batches)jobs.put(key(b.f),workers.submit(b::finish));
            for(Map.Entry<String,Future<Slice>> job:jobs.entrySet()){
                report.slices.put(job.getKey(),await(job.getValue()));
            }
            // Changing only the win basis does not change the competitors or the choices.
            Slice all=report.slices.get("heart-all"),other=report.slices.get("act3-all");
            other.cards=all.cards;other.redCards=all.redCards;other.redScreens=all.redScreens;
            other.neow=all.neow;other.boss=all.boss;
            report.games=count;return report;
        }
    }
    public static TraceReport compute(Path path,Set<String> colors,IntConsumer progress)throws IOException{
        int threads=Math.max(1,Math.min(3,Runtime.getRuntime().availableProcessors()-1));
        ExecutorService workers=Executors.newFixedThreadPool(threads,r->{
            Thread t=new Thread(r,"spire-ledger-trace");t.setDaemon(true);return t;
        });
        try{
            Builder b=new Builder(colors,workers);
            TraceArchive.scan(path,b::add,progress);
            return b.finish();
        }finally{workers.shutdownNow();}
    }
    /** java -cp "build/gson;build/stats-classes" spireledger.stats.TraceReport <projection dir> <colorless-ids.json> <out.json> <source> */
    public static void main(String[] args)throws IOException{
        if(args.length!=4)throw new IllegalArgumentException("usage: TraceReport <projection dir> <colorless-ids.json> <out.json> <source>");
        Set<String> colors=new TreeSet<>();
        try(Reader in=Files.newBufferedReader(Paths.get(args[1]),StandardCharsets.UTF_8)){for(JsonElement e:new JsonParser().parse(in).getAsJsonArray())colors.add(e.getAsString());}
        if(colors.isEmpty())throw new IOException("Empty colorless card list");
        TraceReport r=compute(Paths.get(args[0]),colors,n->{if(n%50000==0&&n>0)System.err.println("TraceReport read "+n);});
        r.format=FORMAT;r.trace=VERSION;r.metrics=Metrics.VERSION;r.standardized=Standardized.VERSION;r.source=args[3];r.colorless=new ArrayList<>(colors);
        if(!r.valid())throw new IOException("Summary failed its own checks");
        Path out=Paths.get(args[2]).toAbsolutePath(),tmp=out.resolveSibling(out.getFileName()+".tmp");
        Files.createDirectories(out.getParent());
        try(Writer w=Files.newBufferedWriter(tmp,StandardCharsets.UTF_8)){new Gson().toJson(r,w);}
        Files.move(tmp,out,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        System.out.println("TraceReport wrote "+r.games+" runs to "+out);
    }
}
