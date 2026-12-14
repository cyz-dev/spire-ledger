package spireledger.stats;

import java.util.*;
import java.nio.file.*;
import java.io.IOException;

/** Exercise the public selection path with a mixed screen and ensure that reset preserves the index. */
public final class ReferenceCheck {
    static void require(boolean b) { if (!b) throw new AssertionError(); }
    static Run.Screen choice(int floor,String picked,String other) {
        return new Run.Screen(1,floor,new LinkedHashSet<>(Arrays.asList(picked,other)),
                "card",picked,"unknown","native",null);
    }
    public static void main(String[] args) throws Exception {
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
        try { TraceArchive.read(tmp.resolve("Greedy5M-p00.run"));throw new AssertionError(); }
        catch(IOException expected) { /* incomplete dataset must not become zero AI runs */ }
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
