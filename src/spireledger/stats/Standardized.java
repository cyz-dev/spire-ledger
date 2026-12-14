package spireledger.stats;

import java.util.*;

/**
 * Standardized rate (metrics.md 6.7, standardized-v2; v1 fitted Skip without reporting it): a Plackett-Luce point estimate over whole choice screens.
 *
 * <p>Each screen is a choice set S with P(pick i | S) = s_i / sum(S), so a pick against strong offers counts for
 * more than one against weak offers; the observed picked/offered rate cannot tell the two apart, which is why both
 * views exist and must not be subtracted. Strengths follow Hunter's MM update s_i = (W_i + a) / (sum over screens
 * holding i of 1 / sum(S) + b) with a = 1 imaginary win and b = 0.01 imaginary appearance, rescaled to geometric
 * mean 1 each round, until every relative change is under 1e-9 or after 2000 rounds. {@link #SKIP} stands for
 * passing the screen (Skip and Singing Bowl alike); it competes and is reported like any other option, so the
 * shares sum to 100 including it. No bootstrap interval. The trace report fits each distinct selection off the render thread.</p>
 */
public final class Standardized {
    public static final String VERSION="standardized-v2",SKIP="SKIP";
    static final double PRIOR_WINS=1,PRIOR_APPEARANCES=.01,TOLERANCE=1e-9,FLOOR=1e-12;static final int ROUNDS=2000;

    /** One fitted universe: every present id (Skip included) to strength share in percent (sums to 100), with the screens and ids behind it. */
    public static final class Act {
        public final boolean available;public final Map<String,Double> share;public final int screens,cards;
        Act(boolean available,Map<String,Double> share,int screens,int cards){this.available=available;this.share=share;this.screens=screens;this.cards=cards;}
    }

    /** Count winners and group each distinct competitor set as it arrives, without retaining individual screens. */
    static final class Fit {
        final Map<String,Integer> index=new LinkedHashMap<>();
        final Map<Choice,Choice> groups=new LinkedHashMap<>();
        Choice probe=new Choice();
        int[] buffer=new int[8],wins=new int[8];int screens,size;
        void addId(String id){
            if(id==null||id.isEmpty())return;
            Integer at=index.get(id);
            if(at==null){at=index.size();index.put(id,at);if(at>=wins.length)wins=Arrays.copyOf(wins,wins.length*2);}
            for(int i=0;i<size;i++)if(buffer[i]==at)return;
            if(size==buffer.length)buffer=Arrays.copyOf(buffer,size*2);
            buffer[size++]=at;
        }
        void add(String picked,Iterable<String> offered,boolean skip){
            size=0;addId(picked);for(String id:offered)addId(id);if(skip)addId(SKIP);record();
        }
        void record(){
            if(size<2)return;
            screens++;wins[buffer[0]]++;Arrays.sort(buffer,0,size);
            probe.set(buffer,size);
            Choice existing=groups.get(probe);
            if(existing!=null){existing.count++;return;}
            probe.ids=Arrays.copyOf(buffer,size);groups.put(probe,probe);probe=new Choice();
        }
        Act finish(){
            int n=index.size();
            if(n<2||screens<2)return new Act(false,Collections.<String,Double>emptyMap(),screens,n);
            boolean[] present=new boolean[n];double[] s=new double[n];
            int length=0;for(Choice key:groups.values())length+=key.length;
            int[] choices=new int[length],ends=new int[groups.size()],multiplicity=new int[groups.size()];
            int g=0,pos=0;
            for(Choice key:groups.values()){
                for(int id:key.ids){present[id]=true;choices[pos++]=id;}
                ends[g]=pos;multiplicity[g++]=key.count;
            }
            Arrays.fill(s,1);
            for(int round=0;round<ROUNDS;round++){
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                double[] exposure=new double[n];
                int from=0;
                for(int j=0;j<ends.length;j++){
                    int end=ends[j];double sum=0;
                    for(int i=from;i<end;i++)sum+=s[choices[i]];
                    if(sum>0){double weight=multiplicity[j]/sum;for(int i=from;i<end;i++)exposure[choices[i]]+=weight;}
                    from=end;
                }
                double[] next=new double[n];double logs=0;int active=0;
                for(int i=0;i<n;i++)if(present[i]){next[i]=Math.max((wins[i]+PRIOR_WINS)/(exposure[i]+PRIOR_APPEARANCES),FLOOR);logs+=Math.log(next[i]);active++;}
                double scale=Math.exp(logs/active),change=0;
                for(int i=0;i<n;i++)if(present[i]){double v=Math.max(next[i]/scale,FLOOR);change=Math.max(change,Math.abs(v/s[i]-1));s[i]=v;}
                if(change<TOLERANCE)break;}
            double total=0;int competing=0;
            for(Map.Entry<String,Integer> e:index.entrySet())if(present[e.getValue()]){total+=s[e.getValue()];if(!e.getKey().equals(SKIP))competing++;}
            Map<String,Double> share=new LinkedHashMap<>();if(total>0)for(Map.Entry<String,Integer> e:index.entrySet())if(present[e.getValue()])share.put(e.getKey(),100*s[e.getValue()]/total);
            // Skip is reported like any option, but one real candidate against Skip alone is still not a ranking.
            boolean available=competing>=2;return new Act(available,available?Collections.unmodifiableMap(share):Collections.<String,Double>emptyMap(),screens,share.size());}
    }
    static final class Choice {
        int[] ids;int length,hash,count=1;
        void set(int[] ids,int length){this.ids=ids;this.length=length;int h=1;for(int i=0;i<length;i++)h=31*h+ids[i];hash=h;}
        public int hashCode(){return hash;}
        public boolean equals(Object o){
            if(!(o instanceof Choice))return false;Choice other=(Choice)o;
            if(length!=other.length)return false;
            for(int i=0;i<length;i++)if(ids[i]!=other.ids[i])return false;return true;
        }
    }
    static void addCards(Map<Integer,Fit> byAct,List<Run> runs){
        for(Run r:runs)if(r.screens.known())for(Run.Screen s:r.screens.value){
            if("known_automation".equals(s.actor))continue;
            boolean card=s.kind.equals("card");if(card&&!s.offered.contains(s.picked))continue;
            byAct.computeIfAbsent(s.act,k->new Fit()).add(card?s.picked:SKIP,s.offered,true);
        }
    }
    static void addNeow(Fit fit,List<Run> runs){
        for(Run r:runs)if(r.neowOffers.known()&&r.neow.known())fit.add(r.neow.value,r.neowOffers.value,false);
    }
    static void addBoss(Map<Integer,Fit> byAct,List<Run> runs){
        for(Run r:runs)if(r.boss.known())for(int i=0;i<r.boss.value.size();i++){
            Run.BossOffer b=r.boss.value.get(i);
            if(b!=null&&b.picked!=null&&!b.picked.isEmpty())byAct.computeIfAbsent(i+1,k->new Fit()).add(b.picked,b.offered,true);
        }
    }
    static Map<Integer,Act> fitEach(Map<Integer,Fit> byAct){
        Map<Integer,Act> out=new TreeMap<>();
        for(Map.Entry<Integer,Fit> e:byAct.entrySet())out.put(e.getKey(),e.getValue().finish());
        return out;
    }
    public static Map<Integer,Act> compute(List<Run> runs){Map<Integer,Fit> fits=new TreeMap<>();addCards(fits,runs);return fitEach(fits);}
    public static Act computeNeow(List<Run> runs){Fit fit=new Fit();addNeow(fit,runs);return fit.finish();}
    public static Map<Integer,Act> computeBoss(List<Run> runs){Map<Integer,Fit> fits=new TreeMap<>();addBoss(fits,runs);return fitEach(fits);}
    /** First non-empty id wins. Ignore duplicate candidates, preserving the original encounter order. */
    public static Act fit(List<String[]> screens){
        Fit fit=new Fit();
        if(screens!=null)for(String[] row:screens)if(row!=null){fit.size=0;for(String id:row)fit.addId(id);fit.record();}
        return fit.finish();
    }
    private Standardized(){}
}
