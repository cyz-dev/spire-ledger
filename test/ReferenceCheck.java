package spireledger.stats;

import java.util.*;
import java.nio.file.*;
import java.io.*;
import java.util.zip.GZIPOutputStream;

/** Exercise the public selection path with a mixed screen and ensure that reset preserves the index. */
public final class ReferenceCheck {
    static void require(boolean b) { if (!b) throw new AssertionError(); }
    static void gz(Path file,String... lines)throws IOException{
        try(Writer w=new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(file)),"UTF-8")){for(String l:lines)w.write(l.replace('\'','"')+"\n");}
    }
    static Run.Screen choice(int floor,String picked,String other) {
        return new Run.Screen(1,floor,new LinkedHashSet<>(Arrays.asList(picked,other)),
                "card",picked,"unknown","native",null);
    }
    static void summaries()throws Exception{
        Set<String> colors=Collections.singleton("Discovery");
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            TraceReport.Builder b=new TraceReport.Builder(colors,pool);
            Stats.Index idx=new Stats.Index();
            for(int i=0;i<513;i++){
                Run r=new Run();r.slot=Fact.of(2,"native");r.character=Fact.of("IRONCLAD","native");r.ascension=Fact.of(20,"native");
                r.sources.add(Fact.NATIVE);r.outcome=Fact.of(i==0?"death":"victory","native");
                r.heart=Fact.of(i>=2,"native");r.act3=Fact.of(i>=1,"native");
                r.deckSize=Fact.amount(i==512?40:24,"native");
                r.combats=Fact.of(Collections.<Run.Combat>emptyList(),"native");
                r.screens=Fact.of(Arrays.asList(choice(1,"Offering","Discovery"),choice(2,"Anger","Offering")),"native");
                r.campfires=Fact.of(Collections.singletonList(new Run.Campfire(1,4,"REST","",Collections.<String>emptyList(),2,true,true,false,false,false,false,false,false)),"native");
                idx.runs.add(r);b.add(r);
            }
            TraceReport report=b.finish();
            Stats.Filter f=new Stats.Filter();f.slot=2;f.colorless=colors;
            for(boolean heart:new boolean[]{true,false})for(String result:Arrays.asList("all","win","loss"))for(boolean red:new boolean[]{false,true}){
                f.result=result;f.heart=heart;f.excludeColorless=red;
                TraceReport.View view=report.view(f);Stats.Selection selection=Stats.select(idx,f,0);
                int n=selection.runs.size();
                require(view.count==n&&view.cards.get(1).screens==n*(red?1:2));
                require(view.metrics.get("campfire_visits:1").numerator==n);
                require(view.metrics.get("win").shown()==result.equals("all"));
                require(view.metrics.get("deck_band:40+").numerator==(result.equals("loss")?0:1));
                Map<String,Metric> expected=Metrics.compute(selection,f);
                require(view.metrics.keySet().equals(expected.keySet()));
                for(String key:expected.keySet()){
                    Metric x=view.metrics.get(key),y=expected.get(key);
                    require(x.numerator==y.numerator&&x.denominator==y.denominator&&x.samples==y.samples&&x.status.equals(y.status));
                }
            }
            f.result="loss";f.minSamples=5;require(!report.view(f).metrics.get("pick:1:Anger").shown());
            f.minSamples=1;require(report.view(f).metrics.get("pick:1:Anger").shown());
            f.ascension=19;require(report.view(f)==null);f.ascension=20;f.character="IRONCLAD";require(report.view(f).count==1);
            f.slOnly=true;require(report.view(f)==null);
            Run changed=idx.runs.get(0);changed.time=Fact.of(1000L,"test");
            try{b.add(changed);throw new AssertionError();}catch(TraceReport.Incompatible expected){}
        }finally{pool.shutdownNow();}
    }
    public static void main(String[] args) throws Exception {
        summaries();
        Run fourth=new Run();fourth.outcome=Fact.of("death","native");fourth.ascension=Fact.of(20,"native");fourth.act3=Fact.of(false,"native");
        fourth.floorReached=Fact.of(52,"native");TraceArchive.completeAct(fourth);require(!Stats.win(fourth,false));
        fourth.floorReached=Fact.of(53,"native");TraceArchive.completeAct(fourth);require(Stats.win(fourth,false)&&!Stats.win(fourth,true));
        Standardized.Act duplicates=Standardized.fit(Arrays.asList(new String[]{"A","A","B"},new String[]{"B","A","B"},new String[]{"C"}));
        require(duplicates.screens==2&&duplicates.cards==2&&duplicates.share.get("A")==50.0&&duplicates.share.get("B")==50.0);

        Set<String> cards=new TraceArchive.Offers(new LinkedHashSet<>(Arrays.asList("Bash","Bash","Anger")),new HashMap<String,String>());
        require(cards.size()==2&&cards.contains("Bash")&&!cards.contains("Discovery")&&new ArrayList<>(cards).equals(Arrays.asList("Bash","Anger")));
        {
        com.google.gson.JsonObject data=new com.google.gson.JsonParser().parse(
            "{'items_purged':['Bash'],'campfire_choices':[{'key':'PURGE','data':'Strike_R'}]}").getAsJsonObject();
        Run old=new Run(),full=new Run();
        old.purges=TraceArchive.removals(data);
        require(old.purges.value.size()==2&&old.purges.value.get("campfire")==1);
        data.addProperty("ai_event_removals",0);data.addProperty("ai_neow_removals",2);data.addProperty("ai_cage_removals",2);
        full.purges=TraceArchive.removals(data);
        Metrics mixed=new Metrics(Arrays.asList(old,full),new Stats.Filter());mixed.runLevel();
        Map<String,Metric> summary=mixed.finish();
        require(summary.get("purge_shop").denominator==2&&summary.get("purge_shop").numerator==2);
        require(summary.get("purge_event").denominator==1&&summary.get("purge_event").numerator==0);
        require(summary.get("purge_total").denominator==1&&summary.get("purge_total").numerator==6);
        data.addProperty("ai_event_removals",-1);
        require(!TraceArchive.removals(data).value.containsKey("total"));
        }
        Run r=new Run();
        r.slot=Fact.of(0,"test");r.deckSize=Fact.of(27,"test");
        r.screens=Fact.of(Arrays.asList(choice(1,"Offering","Discovery"),
                choice(2,"Discovery","Anger"),choice(3,"Anger","Offering"),
                choice(4,"Offering","Anger")),"test");
        Stats.Index idx=new Stats.Index();idx.runs.add(r);
        Stats.Filter f=new Stats.Filter();f.colorless=Collections.singleton("Discovery");
        f.excludeColorless=true;
        Stats.Selection s=Stats.select(idx,f,0);
        require(s.runs.size()==1 && s.runs.get(0).screens.value.size()==2);
        require(s.runs.get(0).deckSize.value==27);
        Map<String,Metric> metrics=Metrics.compute(s,f);
        require(metrics.get("pick:1:Offering").denominator==2);
        require(metrics.get("deck_band:25–29").value()==1&&metrics.get("deck_band:30–34").value()==0);
        require(Metrics.deckBand(14)==0&&Metrics.deckBand(15)==1&&Metrics.deckBand(39)==5&&Metrics.deckBand(40)==6);
        require(!metrics.containsKey("pick:1:Discovery"));
        Standardized.Act a=Standardized.compute(s.runs).get(1);
        require(!a.share.containsKey("Discovery")&&a.screens==2);
        require(Math.abs(a.share.get("Anger")-a.share.get("Offering"))<1e-8);
        f.excludeColorless=false;
        require(Stats.select(idx,f,0).runs.get(0).screens.value.size()==4);
        f.slot=1;require(Stats.select(idx,f,0).runs.isEmpty());
        Path tmp=Files.createTempDirectory(Paths.get(args[0]),"archive-test-");
        try{TraceArchive.scan(tmp,x->{},n->{});throw new AssertionError();}catch(IOException expected){/* no parts is no reference, never zero AI runs */}
        String won="{'play_id':'AI-1','character_chosen':'IRONCLAD','ascension_level':20,'victory':true,'floor_reached':57,'damage_taken':[{'floor':56,'enemies':'The Heart','damage':20,'turns':6}],'card_choices':[{'floor':1,'picked':'Anger','not_picked':['Discovery']}],'ai_last_deck_size':30}";
        String lost="{'play_id':'AI-2','character_chosen':'IRONCLAD','ascension_level':20,'victory':false,'killed_by':'Jaw Worm','floor_reached':3,'damage_taken':[{'floor':3,'enemies':'Jaw Worm','damage':80,'turns':4}],'card_choices':[],'ai_last_deck_size':12}";
        gz(tmp.resolve("p00.jsonl.gz"),won,lost);
        List<Run> scanned=new ArrayList<>();
        require(TraceArchive.scan(tmp,scanned::add,n->{})==2&&scanned.get(0).deckSize.value==30);
        gz(tmp.resolve("p01.jsonl.gz"),won);
        try{TraceArchive.scan(tmp,x->{},n->{});throw new AssertionError();}catch(IOException expected){/* one game in two parts */}
        Files.delete(tmp.resolve("p01.jsonl.gz"));
        Path colorless=tmp.resolve("colorless-ids.json");Files.write(colorless,"[\"Discovery\"]".getBytes("UTF-8"));
        Path summary=tmp.resolve("summary.json");
        TraceReport.main(new String[]{tmp.toString(),colorless.toString(),summary.toString(),"Greedy5M-001 test"});
        TraceReport back=TraceReport.read(summary);
        require(back.games()==2&&"Greedy5M-001 test".equals(back.source()));
        Stats.Filter any=new Stats.Filter();require(back.view(any).count==2);
        any.result="win";require(back.view(any).count==1&&!back.view(any).metrics.get("win").shown());
        any.result="all";any.excludeColorless=true;require(!back.view(any).metrics.containsKey("pick:1:Anger"));
        String json=new String(Files.readAllBytes(summary),"UTF-8");
        Files.write(summary,json.replace(TraceReport.VERSION,"trace-report-0").getBytes("UTF-8"));
        try{TraceReport.read(summary);throw new AssertionError();}catch(IOException expected){/* other definitions are rebuilt, never shown */}
        com.google.gson.JsonObject data=new com.google.gson.JsonParser().parse("{floor_reached:55,items_purchased:[Anger,Anger],item_purchase_floors:[3,54],items_purged:[Strike_R],items_purged_floors:[28],campfire_choices:[{floor:53,key:SMITH,data:Anger,ai_options:[SMITH,REST],ai_grid:[Anger,Bash],ai_act:4,ai_pool:2}]}").getAsJsonObject();
        Run trace=Native.read(data,"2_IRONCLAD","test",new HashMap<String,String>());
        idx.runs.clear();idx.runs.add(trace);f.slot=2;
        metrics=Metrics.compute(Stats.select(idx,f,0),f);
        require(metrics.get("purchase:4:Anger").numerator==1&&metrics.get("purchase:1:Anger").numerator==1);
        require(metrics.get("remove:shop:2:Strike_R").numerator==1);
        require(metrics.get("campfire_pref:4:Bash").denominator==1&&metrics.get("campfire_pref:4:Bash").numerator==0);
        require(metrics.get("campfire_count:4:Anger").numerator==1);
        System.out.println("ReferenceCheck PASS");
    }
}
