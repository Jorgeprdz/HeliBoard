// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;
import android.content.Context;import android.content.Intent;import android.os.Build;import android.os.Bundle;import android.os.Handler;import android.os.Looper;
import android.speech.*;import java.util.*;
/** Strict on-device recognition. Never falls back to a recognition service that may use cloud. */
public final class LocalSpeechRecognizer implements AutoCloseable,RecognitionListener {
 public interface Callback {void transcript(String text);void failed(int code);
  /** Replaces the keyboard-only provisional preview; never commit this to the editor. */
  default void partial(String text){}
  default void ready(){}
 }
 private boolean pendingSupport;
 private boolean ready;
 private final ArrayDeque<String> alternatives = new ArrayDeque<>();
 private List<String> hints = Collections.emptyList();
 private SpeechRecognizer recognizer;private final Callback callback;private final Handler main=new Handler(Looper.getMainLooper());
 private final Runnable deadline=()->failed(SpeechRecognizer.ERROR_SPEECH_TIMEOUT);
 public LocalSpeechRecognizer(Context context,Callback callback){this.callback=callback;
  if(Build.VERSION.SDK_INT<31||!SpeechRecognizer.isOnDeviceRecognitionAvailable(context))throw new IllegalStateException("On-device recognition unavailable");
  recognizer=SpeechRecognizer.createOnDeviceSpeechRecognizer(context);recognizer.setRecognitionListener(this);
 }
 public void start(String language){start(language,Collections.emptyList());}
 public void start(String language,List<String> vocabulary) {
  hints = new ArrayList<>(vocabulary);
  main.postDelayed(deadline,120000);
  if (!"auto".equals(language) || Build.VERSION.SDK_INT < 33) {
   listen(language);
   return;
  }
  pendingSupport = true;
  main.postDelayed(supportTimeout, 900);
  try {
   recognizer.checkRecognitionSupport(buildIntent("es-MX", hints, Build.VERSION.SDK_INT),
     main::post, new RecognitionSupportCallback() {
      public void onSupportResult(RecognitionSupport support) {
       select(support.getInstalledOnDeviceLanguages());
      }
      public void onError(int error) { select(Collections.emptyList()); }
     });
  } catch (RuntimeException unsupported) { select(Collections.emptyList()); }
 }
 private final Runnable supportTimeout = () -> select(Collections.emptyList());
 static List<String> preferredLocales(List<String> installed) {
  LinkedHashSet<String> spanish = new LinkedHashSet<>();
  for (String country : Arrays.asList("es-MX", "es-US", "es-ES", "es"))
   for (String tag : installed)
    if (country.equalsIgnoreCase(tag.replace('_','-'))) spanish.add(country);
  for (String tag : installed)
   if (tag.toLowerCase(Locale.ROOT).startsWith("es-")) spanish.add(tag);
  if (spanish.isEmpty()) spanish.addAll(Arrays.asList("es-MX","es-US","es-ES"));
  return new ArrayList<>(spanish);
 }
 private void select(List<String> installed) {
  if (!pendingSupport || recognizer == null) return;
  pendingSupport = false;
  main.removeCallbacks(supportTimeout);
  alternatives.addAll(preferredLocales(installed));
  boolean bilingual = installed.contains("es-MX") && installed.contains("en-US");
  listen(bilingual ? "auto" : alternatives.removeFirst());
 }
 private void listen(String language) {
  if (recognizer == null) return;
  try { recognizer.startListening(buildIntent(language,hints,Build.VERSION.SDK_INT)); }
  catch (RuntimeException unavailable) { failed(SpeechRecognizer.ERROR_CLIENT); }
 }
 static Intent buildIntent(String language,List<String> vocabulary,int sdk){Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
  intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
  intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,"auto".equals(language)?"es-MX":language);
  intent.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);
  intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true);
  if(sdk>=33&&!vocabulary.isEmpty())intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,new ArrayList<>(vocabulary));
  if(sdk>=33)intent.putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING,RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY);
  if(sdk>=34&&"auto".equals(language)){
   ArrayList<String> languages=new ArrayList<>(Arrays.asList("es-MX","en-US"));
   intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION,true);
   intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,languages);
   intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_HIGH_PRECISION);
   intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,new ArrayList<>(languages));
  }
  return intent;
 }
 public static String message(int code) {
  switch(code) {
   case SpeechRecognizer.ERROR_NO_MATCH: return "No entendí la frase. Intenta otra vez.";
   case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return "No se detectó voz.";
   case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: return "El servicio de voz está ocupado.";
   case SpeechRecognizer.ERROR_AUDIO: return "No se pudo leer el micrófono.";
   case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return "Revisa el permiso del micrófono.";
   case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE: return "Descarga el idioma";
   case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: return "Idioma no admitido";
   default: return "Reconocimiento local no disponible ("+code+").";
  }
 }
 public void stop(){
  alternatives.clear();
  if (pendingSupport) { failed(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); return; }
  if(recognizer!=null)recognizer.stopListening();
 }
 private void failed(int code){close();callback.failed(code);}
 @Override public void close(){pendingSupport=false;main.removeCallbacks(supportTimeout);main.removeCallbacks(deadline);if(recognizer!=null){SpeechRecognizer old=recognizer;recognizer=null;old.cancel();old.destroy();}}
 public void onReadyForSpeech(Bundle params){if(recognizer!=null){ready=true;alternatives.clear();callback.ready();}}public void onBeginningOfSpeech(){}public void onRmsChanged(float rms){}public void onBufferReceived(byte[] buffer){}public void onEndOfSpeech(){}
 public void onError(int error){
  if (recognizer == null) return;
  if (!ready && !alternatives.isEmpty() && (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
          || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)) {
   String next = alternatives.removeFirst();
   main.post(() -> listen(next));
   return;
  }
  failed(error);
 }
 public void onResults(Bundle results){if(recognizer==null)return;ArrayList<String> values=results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);close();if(values==null||values.isEmpty())callback.failed(SpeechRecognizer.ERROR_NO_MATCH);else callback.transcript(values.get(0));}
 public void onPartialResults(Bundle results){
  if(recognizer==null||results==null)return;
  ArrayList<String> values=results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
  if(values==null||values.isEmpty())return;
  String text=values.get(0);if(text!=null&&text.length()<=16384)callback.partial(text);
 }
 public void onEvent(int type,Bundle params){}
}
