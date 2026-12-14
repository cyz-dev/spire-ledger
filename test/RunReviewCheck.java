package spireledger;

import com.google.gson.*;
import java.util.*;

public final class RunReviewCheck {
    static JsonObject json(String text){return new JsonParser().parse(text).getAsJsonObject();}
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static JsonObject mod(String id,String version){JsonObject m=new JsonObject();m.addProperty("id",id);m.addProperty("version",version);return m;}
    public static void main(String[] args){
        JsonArray attempts=new JsonArray();List<String> branches=Arrays.asList("a","b");
        JsonObject point=json("{type:'checkpoint',branch_id:'a',seq:1,checkpoint_id:'save'}"),old=json("{type:'floor',branch_id:'a',seq:2,floor:4}");
        JsonObject load=json("{type:'load',branch_id:'b',seq:3,parent_checkpoint_id:'save',parent_status:'local_checkpoint_found'}"),end=json("{type:'ending',branch_id:'b',seq:4}");
        for(JsonObject e:Arrays.asList(point,old,load,end))attempts.add(e);
        check(HistoryScreen.attemptRecords(attempts,0,branches).equals(Arrays.asList(point,load,end)),"final path stops at the parent checkpoint");
        check(HistoryScreen.attemptRecords(attempts,1,branches).equals(Arrays.asList(point,old,load,end)),"raw attempts preserve file order");
        check(HistoryScreen.attemptRecords(attempts,2,branches).equals(Arrays.asList(point,old))&&HistoryScreen.attemptRecords(attempts,3,branches).equals(Arrays.asList(load,end)),"individual branches preserve their own records");
        load.addProperty("parent_status","unknown");
        check(HistoryScreen.attemptRecords(attempts,0,branches).equals(Arrays.asList(load,end)),"unresolved parent stays out of the final path");
        JsonObject unsupportedRun=json("{snapshots:[{floor:6,availability:'unsupported'},{floor:10,availability:'unsupported'}]}");
        check(HistoryScreen.turnUnavailableReason(unsupportedRun,6).equals("unsupported"),"floor with an unsupported point explains the mod combination");
        check(HistoryScreen.turnUnavailableReason(unsupportedRun,56).equals("unsupported"),"floor without points in an unsupported run still explains the mod combination");
        JsonObject mixed=json("{snapshots:[{floor:6,availability:'recorded'},{floor:10,availability:'missing'}]}");
        check(HistoryScreen.turnUnavailableReason(mixed,10).equals("missing"),"late observation stays a per-floor reason");
        check(HistoryScreen.turnUnavailableReason(mixed,56).equals("none"),"supported run without points on a floor stays generic");
        check(HistoryScreen.turnUnavailableReason(json("{}"),56).equals("none"),"manifest without snapshots stays generic");
        List<JsonObject> records=new ArrayList<>();
        records.add(json("{type:'floor',state:{floor:1,act:1,room:'MonsterRoom',hp:70,gold:99}}"));
        JsonObject choice=json("{type:'decision',decision_id:'one',floor:1,candidate_id:'a',before:{floor:1,act:1,hp:68,gold:99},candidates:[{candidate_id:'a',card:{id:'Bash',upgrades:0}}]}");
        records.add(choice);records.add(Recorder.copy(choice));
        records.add(json("{type:'result',decision_id:'one',status:'confirmed',after:{floor:1,act:1,hp:68,gold:115}}"));
        records.add(json("{type:'floor',state:{floor:18,act:2,room:'RestRoom',hp:68,gold:115}}"));
        records.add(json("{type:'build_change',status:'pending',floor:18}"));
        records.add(json("{type:'build_change',status:'settled',floor:18,before:{floor:18,hp:68},after:{floor:18,hp:75}}"));
        records.add(json("{type:'build_change',status:'settled',floor:18,before:{floor:18,act:2,room:'RestRoom',hp:75},after:{floor:18,act:3,room:'EmptyRoom',hp:75}}"));
        String original=records.toString();RunReviewModel model=new RunReviewModel(records);
        check(model.floors.size()==2&&model.floors.get(1).act==2,"recorded floors and acts only");
        check(model.floors.get(0).decisions.size()==1&&model.confirmed(choice),"duplicate decision is one confirmed choice");
        check(model.floors.get(0).first.get("hp").getAsInt()==70&&model.floors.get(0).last.get("gold").getAsInt()==115,"first and last observations");
        check(model.floors.get(1).changes.size()==2&&model.finalState.get("hp").getAsInt()==75,"settled changes and final anchor");
        check(model.floors.get(1).act==2&&model.floors.get(1).room.equals("RestRoom"),"act transition stays with originating floor and retains recorded room");
        check(original.equals(records.toString()),"projection never edits source");
        records.add(json("{type:'result',decision_id:'one',status:'cancelled'}"));
        check(!new RunReviewModel(records).confirmed(choice),"conflicting results remain unconfirmed");
        JsonObject state=json("{deck:[{id:'Strike_R',instance_id:'a',upgrades:0,base_damage:6},{id:'Strike_R',instance_id:'b',upgrades:0,base_damage:6},{id:'Strike_R',upgrades:1,base_damage:9},{id:'Strike_R',upgrades:0,base_damage:8}]}");
        List<RunReviewModel.CardCount> deck=RunReviewModel.deck(state);
        check(deck.size()==3&&deck.get(0).count==2,"combine equal cards while retaining upgrades and permanent values");
        JsonArray mods=new JsonArray();mods.add(mod("basemod","5.56.0"));mods.add(mod("stslib","2.12.0"));mods.add(mod("spire-ledger","0.5.0-beta.1"));
        check(ReplayEnvironment.accepts(mods),"base supported");
        for(Map.Entry<String,String> e:ReplayEnvironment.OPTIONAL.entrySet())mods.add(mod(e.getKey(),e.getValue().replace("+","")));
        check(ReplayEnvironment.accepts(mods),"player eight-mod combination supported");
        mods.add(mod("sts1solver","0.9.6"));check(!ReplayEnvironment.accepts(mods),"duplicate rejected");mods.remove(mods.size()-1);
        JsonObject solver=mods.get(4).getAsJsonObject();check("sts1solver".equals(Recorder.string(solver,"id")),"fixture order: solver at 4");
        for(String v:new String[]{"0.9.6","0.9.7","0.10.0","1.0"}){solver.addProperty("version",v);check(ReplayEnvironment.accepts(mods),"solver "+v+" accepted as 0.9.6 or later");}
        for(String v:new String[]{"0.9.5","0.9.4-test","0.9.7-rc1",""}){solver.addProperty("version",v);check(!ReplayEnvironment.accepts(mods),"solver "+v+" rejected");}
        solver.addProperty("version","0.9.6");
        check(ReplayEnvironment.carried("coloredmap","2.4.1")&&ReplayEnvironment.carried("CardImageReplacer","2.0"),"practice carries reviewed mods at their exact version");
        check(!ReplayEnvironment.carried("coloredmap","2.4.0")&&!ReplayEnvironment.carried("loadout","1.2.4"),"practice leaves other versions and unreviewed mods out");
        check(!ReplayEnvironment.carried("sts1solver","0.9.7")&&!ReplayEnvironment.carried("superfastmode","1.0.8"),"the solver stays out of practice and SuperFastMode is copied separately");
        HistoryScreen.mouseDown=false;HistoryScreen.lostClicks=0;HistoryScreen.watchClicks(true,true);HistoryScreen.watchClicks(true,false);HistoryScreen.watchClicks(false,false);
        check(HistoryScreen.lostClicks==0,"a click the game reported, then held and released, is not lost");
        HistoryScreen.watchClicks(true,false);HistoryScreen.watchClicks(false,false);HistoryScreen.watchClicks(true,false);check(HistoryScreen.lostClicks==2,"two presses with no click flag count as taken by another mod");
        HistoryScreen.lostClicks=0;
        JsonObject size=new JsonObject();size.addProperty("screen_w",1920);size.addProperty("screen_h",1080);
        check(TurnAdapter.windowScale(size,480,1920,1080)==null,"same window, no rescale");
        float[] half=TurnAdapter.windowScale(size,480,960,540);check(half!=null&&Math.abs(half[0]-.5f)<1e-6&&Math.abs(half[1]-.5f)<1e-6,"1920x1080 capture in a 960x540 window halves positions");
        float[] legacy=TurnAdapter.windowScale(new JsonObject(),480,1024,768);check(legacy!=null&&Math.abs(legacy[0]-1024f/1920)<1e-6&&Math.abs(legacy[1]-768f/1440)<1e-6,"an old snapshot reads its width back from the player's x at WIDTH*0.25");
        mods.get(4).getAsJsonObject().addProperty("version","unknown");check(!ReplayEnvironment.accepts(mods),"unverified version rejected");
        check(!ReplayEnvironment.accepts(new JsonArray()),"missing requirements rejected");
        System.out.println("RunReviewCheck PASS: read-only floor projection, choice conflicts, deck grouping and version boundary");
    }
}
