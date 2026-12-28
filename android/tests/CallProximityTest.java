package org.offlineconnect;
public final class CallProximityTest {
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        check(CallProximityGuard.isNear(0f,5f),"binary near");
        check(!CallProximityGuard.isNear(5f,5f),"binary far");
        check(CallProximityGuard.isNear(1f,2f),"short-range analog near");
        check(!CallProximityGuard.isNear(2f,2f),"short-range max far");
        check(CallProximityGuard.isNear(4.9f,100f),"long-range near cutoff");
        check(!CallProximityGuard.isNear(5f,100f),"long-range far cutoff");
        check(!CallProximityGuard.isNear(-1f,5f),"negative rejected");
        check(!CallProximityGuard.isNear(Float.NaN,5f),"invalid reading");
        check(!CallProximityGuard.isNear(0f,0f),"invalid range");
        System.out.println("PASS CallProximityTest: 9 proximity thresholds");
    }
}
