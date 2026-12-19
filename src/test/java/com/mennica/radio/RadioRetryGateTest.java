package com.mennica.radio;
import org.junit.Test;
import static org.junit.Assert.*;
public class RadioRetryGateTest {
 @Test public void backoffAndRecovery() {
  MennicaRadioPlugin.RetryGate gate = new MennicaRadioPlugin.RetryGate(2000L);
  assertTrue(gate.ready("a",0));
  gate.failed("a",null,0);
  assertFalse(gate.ready("a",3999));
  assertTrue(gate.ready("a",4000));
  gate.failed("a","120",4000);
  assertFalse(gate.ready("a",123999));
  assertTrue(gate.ready("a",124000));
  gate.success("a");
  assertTrue(gate.ready("a",124001));
 }
 @Test public void newTokenIgnoresOldFailure() {
  MennicaRadioPlugin.RetryGate gate = new MennicaRadioPlugin.RetryGate(5000L);
  assertTrue(gate.ready("a",0));
  gate.failed("a","120",0);
  assertTrue(gate.ready("b",1));
  gate.failed("a","120",2);
  assertTrue(gate.ready("b",3));
 }
}
