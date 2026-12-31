package helium314.keyboard.latin.ai;
import helium314.keyboard.latin.ai.local.LocalContextReviewer;
import java.nio.file.*;
import java.util.*;
public final class CorpusAudit {
 public static void main(String[] args) throws Exception {
  LocalContextReviewer.Lexicon lex=new LocalContextReviewer.Lexicon(){
   public boolean valid(String w){return Arrays.asList("la","casa","voy","tactic","bien","mi","el","cine").contains(w);}
   public boolean preserved(String w){return w.equals("tactic");}
   public List<String> candidates(String w){return Collections.emptyList();}
  };
  for(String line:Files.readAllLines(Paths.get(args[0]))){
   String[] p=line.split("[|]");
   long t=System.nanoTime();
   var c=AutomaticCorrectionPolicy.choose(p[0],p[1],lex,Collections.emptySet());
   long us=(System.nanoTime()-t)/1000;
   String actual=c==null?p[0]:p[0].substring(0,c.start)+c.replacement+p[0].substring(c.end);
   System.out.println((actual.equals(p[2].equals("accept")?p[1]:p[0])?"PASS":"FAIL")+"|"+p[2]+"|"+us+"|"+p[0]+"|"+actual);
  }
 }
}
