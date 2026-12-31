package helium314.keyboard.settings;
import java.security.*;
import java.io.*;
import java.util.concurrent.CancellationException;
import org.junit.*;
import static org.junit.Assert.*;
public class UpdatePolicyTest {
 static KeyPair keys;
 static String host="https://test.invalid/manifest";
 static String body="TACTIC1\napp\n11\nhttps://test.invalid/app.apk\n3\nba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad\nTest";
 @BeforeClass public static void setup()throws Exception{
  KeyPairGenerator g=KeyPairGenerator.getInstance("RSA");g.initialize(2048);keys=g.generateKeyPair();
 }
 static UpdatePolicy signed(String s,boolean tamper)throws Exception{
  Signature sig=Signature.getInstance("SHA256withRSA");
  sig.initSign(keys.getPrivate());sig.update(s.getBytes("UTF-8"));
  return UpdatePolicy.verify((tamper?s+"!":s).getBytes("UTF-8"),sig.sign(),keys.getPublic(),"app",10,host);
 }
 static void fetch(String input,long free,long current,boolean go)throws Exception{
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  signed(body,false).download(new ByteArrayInputStream(input.getBytes("UTF-8")),out,free,current,b->go);
  assertEquals("abc",out.toString("UTF-8"));
 }
 @Test public void success()throws Exception{fetch("abc",2000000,10,true);}
 @Test(expected=SecurityException.class) public void signature()throws Exception{signed(body,true);}
 @Test(expected=SecurityException.class) public void wrongPackage()throws Exception{signed(body.replace("app","other"),false);}
 @Test(expected=SecurityException.class) public void http()throws Exception{signed(body.replace("https","http"),false);}
 @Test(expected=SecurityException.class) public void otherHost()throws Exception{signed(body.replace("test.invalid","else.invalid"),false);}
 @Test(expected=SecurityException.class) public void downgrade()throws Exception{signed(body.replace("11","9"),false);}
 @Test(expected=SecurityException.class) public void repeat()throws Exception{fetch("abc",2000000,11,true);}
 @Test(expected=SecurityException.class) public void corrupt()throws Exception{fetch("abd",2000000,10,true);}
 @Test(expected=SecurityException.class) public void truncated()throws Exception{fetch("ab",2000000,10,true);}
 @Test(expected=IOException.class) public void fullDisk()throws Exception{fetch("abc",0,10,true);}
 @Test(expected=CancellationException.class) public void cancel()throws Exception{fetch("abc",2000000,10,false);}
}
