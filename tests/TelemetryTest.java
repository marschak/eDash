package local.e36dash;

import java.util.BitSet;

public final class TelemetryTest {
    public static void main(String[] args) {
        for(boolean ratio:new boolean[]{true,false}) {
            BmwMap map=new BmwMap();
            map.ratio=ratio;
            int[] block=new int[17];
            block[0]=254;
            block[ratio?16:12]=75;
            map.ram(BmwMap.RAM[ratio?0:2],block,100);
            int rpm=map.rpm(100);
            assert rpm==(ratio?3000:750);
            map.clear();
            map.ram(ratio?new int[]{0,207,1}:new int[]{24,139,1},new int[]{254,75},200);
            assert map.rpm(200)==rpm;
            assert map.rpm(2200)==-1;
            BmwMap.PollOrder order=new BmwMap.PollOrder();
            BitSet seen=new BitSet(), rejected=new BitSet();
            for(int i=0;i<140;i++) {
                int n=order.next(ratio,rejected);
                seen.set(n);
                assert (n==(ratio?8:10))==(i%2==0);
            }
            assert seen.cardinality()==(ratio?6:8);
            rejected.or(seen);
            assert order.next(ratio,rejected)==-1;
        }
        assert Metrics.decode(12,new int[]{46,224})==3000;
        assert Metrics.decode(66,new int[]{54,76})==13.9;
        assert Metrics.decode(92,new int[]{130})==90;
        assert Metrics.decode(16,new int[]{1,44})==3;
        assert Metrics.decode(14,new int[]{148})==10;
        ObdPoll poll=new ObdPoll();
        BitSet seen=new BitSet();
        int rpm=0;
        for(int i=0;i<600;i++){
            int pid=poll.next(i*100L,p->true);
            if(pid==12) rpm++;
            seen.set(pid);
            Metrics.decode(pid,new int[Metrics.length(pid)]);
        }
        assert rpm==300;
        for(Metrics m:Metrics.OBD) if(m.id!=Metrics.BOOST) assert seen.get(m.id);
        System.out.println("Telemetry OK");
    }
}
