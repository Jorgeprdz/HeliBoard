// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import helium314.keyboard.latin.LatinIME;
import helium314.keyboard.latin.suggestions.SuggestionStripView;
import androidx.appcompat.app.AlertDialog;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.SpannedString;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.TextView;
import helium314.keyboard.latin.utils.DialogUtilsKt;
import java.util.*;

/** Manual tools and separately opted-in bounded current-editor correction. Never reads global clipboard. */
public final class AiKeyboardAssistant {
    private final LatinIME ime;
    private final java.util.function.LongSupplier localReviewTime;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AiSessionCoordinator automaticGemini = new AiSessionCoordinator(action -> main.post(action));
    private final AutomaticReviewGate automaticGate = new AutomaticReviewGate();
    private final Runnable automaticDebounce = this::runAutomaticGemini;
    private long automaticRetryAfter;
    private void cancelAutomaticGemini() {
        main.removeCallbacks(automaticDebounce); automaticGate.invalidate(); automaticGemini.cancel();
    }
    private String scheduledEngine = "";
    public void scheduleAutomaticGemini() {
        if(!AiSettingsActivity.automaticNetworkAllowed(ime)||typingProtected())return;
        scheduledEngine = AiSettingsActivity.engine(ime);
        automaticGate.boundary(android.os.SystemClock.elapsedRealtime());
        main.removeCallbacks(automaticDebounce);
        main.postDelayed(automaticDebounce,automaticGate.delay(android.os.SystemClock.elapsedRealtime()));
    }
    private void runAutomaticGemini() {
        long now=android.os.SystemClock.elapsedRealtime();
        if(!scheduledEngine.equals(AiSettingsActivity.engine(ime))||!automaticGate.ready(now)||now<automaticRetryAfter||!AiSettingsActivity.automaticNetworkAllowed(ime)
            ||typingProtected()||(strip!=null&&strip.isAiActive()))return;
        EditorSnapshot base=capture();
        if(base==null||base.start!=base.end||ime.getAiInputConnection().hasSlowInputConnection())return;
        CharSequence raw=ime.getAiInputConnection().getTextBeforeCursor(512,0);
        if(raw==null||raw.length()==0)return;
        String source=raw.toString();
        CharSequence suffix=ime.getCurrentInputConnection().getTextAfterCursor(1,0);
        if(suffix==null||suffix.length()!=0||source.trim().indexOf(' ')<0 && Character.isLetter(source.charAt(source.length()-1)))return;
        source=AutomaticCorrectionPolicy.context(source,base.start);
        if(source.trim().length()<3||SensitiveInputPolicy.sensitiveText(source))return;
        final String engine=scheduledEngine;
        final String text=source,key=AiSettingsActivity.readKey(ime),model=AiSettingsActivity.readModel(ime);
        if(key.isEmpty()||model.isEmpty()){AiSettingsActivity.setAutomaticStatus(ime,"Configura la clave una vez y pulsa Guardar y conectar");return;}
        automaticGate.started(now);
        final boolean[] complete={false};
        automaticGemini.submit(cancel->{
            helium314.keyboard.latin.ai.provider.GeminiProvider.Result result=new helium314.keyboard.latin.ai.provider.GeminiProvider().generate(key,model,
                helium314.keyboard.latin.ai.provider.GeminiOperation.AUTOMATIC_CORRECTION,"",null,text,
                new helium314.keyboard.latin.ai.provider.GeminiProvider.Cancellation(){public boolean cancelled(){return cancel.cancelled();}public void onCancel(Runnable action){cancel.onCancel(action);}});
            complete[0]=result.complete;return result.text;
        },(value,error)->{
            if(!engine.equals(AiSettingsActivity.engine(ime))||!AiSettingsActivity.automaticNetworkAllowed(ime)||typingProtected()||!base.matches(capture()))return;
            CharSequence latest=ime.getAiInputConnection().getTextBeforeCursor(text.length(),0);
            if(latest==null||!text.contentEquals(latest))return;
            if(error!=null){
                long delay=15000;
                if(error instanceof helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException){
                    helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException failure=(helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException)error;
                    if(failure.error==helium314.keyboard.latin.ai.provider.GeminiProvider.Error.RATE_LIMITED)delay=Math.max(60000,Math.min(900000,failure.retryAfterMillis));
                    if(failure.error==helium314.keyboard.latin.ai.provider.GeminiProvider.Error.UNAUTHORIZED||failure.error==helium314.keyboard.latin.ai.provider.GeminiProvider.Error.FORBIDDEN||failure.error==helium314.keyboard.latin.ai.provider.GeminiProvider.Error.MODEL_UNAVAILABLE)delay=300000;
                }
                automaticRetryAfter=android.os.SystemClock.elapsedRealtime()+delay;
                AiSettingsActivity.setAutomaticStatus(ime,providerError(error));return;
            }
            if(!complete[0]){AiSettingsActivity.setAutomaticStatus(ime,"Respuesta incompleta; se conserva tu texto");return;}
            helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction=AutomaticCorrectionPolicy.choose(text,value,personalLexicon(),AiSettingsActivity.rejectedCorrections(ime));
            if(correction!=null && ime.hasAiComposition()) {
                ime.finishCompositionForVoice();
                if(!base.matches(capture()))return;
            }
            if(correction!=null&&applyBoundary(base,text,correction))AiSettingsActivity.setAutomaticStatus(ime,"Corrección automática aplicada");
            else AiSettingsActivity.setAutomaticStatus(ime,"Revisado; texto conservado");
        },35000);
    }
    private final AiSessionCoordinator session = new AiSessionCoordinator(action -> main.post(action));
    private int selectionStart = -1, selectionEnd = -1;
    private int generation = 0;
    private String selected = "";
    private String proposed = "";
    private String address = "";
    private String phone = "";
    private String clabe = "";
    private String email = "";
    private SuggestionStripView strip;
    private final AiResultReview review = new AiResultReview();
    private final AiEditTransaction edits = new AiEditTransaction();
    private final helium314.keyboard.latin.ai.dictation.DictationSession dictation=new helium314.keyboard.latin.ai.dictation.DictationSession();
    private helium314.keyboard.latin.ai.dictation.LocalSpeechRecognizer speech;
    private helium314.keyboard.latin.ai.dictation.SmartDictationController smartDictation;
    private long dictationTicket;
    private EditorSnapshot dictationBase;
    private void startLocalDictation(final boolean polish){
        if(!AiSettingsActivity.dictationEnabled(ime)||privateField()){show("Dictado no disponible en este campo","Cerrar");return;}
        boolean permission=Build.VERSION.SDK_INT<23||ime.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED;
        if(!permission){ime.startActivity(new Intent(ime,helium314.keyboard.latin.ai.dictation.DictationPermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
        dictationBase=capture();
        if(dictationBase==null||SensitiveInputPolicy.sensitiveText(dictationBase.original)){show("No dictar sobre texto protegido","Cerrar");return;}
        dictationTicket=dictation.begin(dictationBase,true,privateField());
        if(dictationTicket<0){show("Dictado ocupado","Cancelar");return;}
        final long ticket=dictationTicket;
        try {
            speech=new helium314.keyboard.latin.ai.dictation.LocalSpeechRecognizer(ime,new helium314.keyboard.latin.ai.dictation.LocalSpeechRecognizer.Callback(){
                public void ready(){
                    if (ticket == dictationTicket && dictation.state() == helium314.keyboard.latin.ai.dictation.DictationSession.State.RECORDING)
                        show("Escuchando en el dispositivo…","Detener dictado","Cancelar");
                }
                public void partial(String text){
                    if(dictation.state()==helium314.keyboard.latin.ai.dictation.DictationSession.State.RECORDING&&!privateField()&&AiSettingsActivity.dictationEnabled(ime)&&dictation.partial(ticket,capture(),text))
                        show(text.isEmpty()?"Escuchando…":text,"Detener dictado","Cancelar");
                }
                public void transcript(String text){if(ticket!=dictationTicket)return;dictation.stop(ticket);if(!privateField()&&AiSettingsActivity.dictationEnabled(ime)&&dictation.result(ticket,capture(),text)){
                    EditorSnapshot base=dictationBase;
                    String result = polish ? helium314.keyboard.latin.ai.dictation.LocalPolish.apply(
                            text, base.start == 0 && !base.hasSelection()) : text;
                    finishAutomatic(base,result);
                }else reset(false);}
                public void failed(int code){if(dictationTicket!=ticket)return;dictation.cancel();dictationBase=null;
                    if(speech!=null){speech.close();speech=null;}
                    show(helium314.keyboard.latin.ai.dictation.LocalSpeechRecognizer.message(code),"Dictado local","Configurar voz local","Cerrar");}
            });
            show("Preparando micrófono…","Cancelar");
            speech.start(AiSettingsActivity.dictationLanguage(ime),AiSettingsActivity.readVocabulary(ime));
        }catch(RuntimeException e){if(speech!=null)speech.close();speech=null;dictation.cancel();dictationBase=null;show("Instala o configura un motor de reconocimiento sin conexión","Configurar voz local","Cerrar");}
    }
    private final helium314.keyboard.latin.ai.local.PersonalTypingStore personal;
    private String automaticOriginal="",automaticLanguage="";
    private String typingLanguage(){
        java.util.Locale locale=helium314.keyboard.latin.RichInputMethodManager.getInstance().getCurrentSubtypeLocale();
        return "es".equals(locale.getLanguage())?"es-MX":"en".equals(locale.getLanguage())?"en-US":"";
    }
    /** Called only for an explicit candidate selection, before native commit. */
    public void onExplicitCandidate(String typed,String chosen){
        if(!AiSettingsActivity.typingEnabled(ime)||typingProtected())return;
        CharSequence context=ime.getAiInputConnection().getTextBeforeCursor(512,0);
        if(context==null||SensitiveInputPolicy.sensitiveText(context))return;
        if(typed.equals(chosen))personal.keepWord(chosen,typingLanguage());
        else personal.accept(typed,chosen,typingLanguage());
    }
    private boolean finishAutomatic(EditorSnapshot base,String value){
        automaticOriginal="";automaticLanguage="";
        boolean accepted=base.hasSelection()?automaticEdits.apply(base,value,target(base.original)):
            automaticEdits.applySpan(base,base.start,base.end,"",value,target(""));
        dictation.cancel();dictationBase=null;
        if(speech!=null){speech.close();speech=null;}
        if(!accepted){show("El editor rechazó el cambio","Cerrar");return false;}
        automaticReplacement=value;automaticAfter=capture();
        CharSequence after=ime.getAiInputConnection().getTextBeforeCursor(2048,0);
        automaticContext=after==null?"":after.toString();
        if(strip!=null)strip.closeAiChoices();
        return true;
    }
    private long revision;
    private boolean ownEdit;
    private String undoText = "";
    private AlertDialog reviewDialog;
    private String pendingAction = "", tone = "", language = "en-US";
    private final helium314.keyboard.latin.ai.local.ObservedLexicon lexicon=new helium314.keyboard.latin.ai.local.ObservedLexicon();
    private final AiSessionCoordinator localSession=new AiSessionCoordinator(action->main.post(action));
    private EditorSnapshot localBase;
    private helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction localCorrection;
    private String localContext="";
    private int localOffset;
    private CharSequence localOriginal;
    private final Runnable localDebounce=this::reviewLocal;
    private final AiSessionCoordinator continuousSession=new AiSessionCoordinator(action->main.post(action));
    private long continuousEpoch;
    private boolean continuousRunning;
    private QueuedReview latestReview;
    private static final class QueuedReview {
        final EditorSnapshot base;final String context;
        final helium314.keyboard.latin.ai.local.ContinuousReviewAnchor anchor;
        QueuedReview(EditorSnapshot b,String c,helium314.keyboard.latin.ai.local.ContinuousReviewAnchor a){base=b;context=c;anchor=a;}
    }
    private final LinkedHashSet<Integer> offeredSpans=new LinkedHashSet<>(),examinedSources=new LinkedHashSet<>();
    private final java.util.ArrayDeque<PendingReview> pendingReviews=new java.util.ArrayDeque<>();
    private static final class PendingReview {
        final helium314.keyboard.latin.ai.local.ContinuousReviewAnchor anchor;
        final java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> corrections;
        PendingReview(helium314.keyboard.latin.ai.local.ContinuousReviewAnchor a,java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> c){anchor=a;corrections=c;}
    }
    private void invalidateContinuous(){
        continuousEpoch++;continuousSession.cancel();continuousRunning=false;latestReview=null;pendingReviews.clear();examinedSources.clear();
    }
    public void onMemoryPressure(){invalidateContinuous();}
    public void onInputSubmitted(){cancelAutomaticGemini();invalidateContinuous();}
    private helium314.keyboard.latin.ai.local.ContinuousReviewAnchor anchor(EditorSnapshot base,String context){
        return new helium314.keyboard.latin.ai.local.ContinuousReviewAnchor(base.editor,base.packageName,base.fieldId,
            continuousEpoch,base.start-context.length(),context);
    }
    private boolean anchorMatches(helium314.keyboard.latin.ai.local.ContinuousReviewAnchor anchor,EditorSnapshot now,String before){
        return now!=null&&anchor.matches(now.editor,now.packageName,now.fieldId,continuousEpoch,now.start,now.end,before);
    }
    private volatile String localReviewPhase="idle";
    private volatile String localLexiconDiagnostics="";
    private volatile int localReviewBoundaries,localReviewValidated,localReviewProposals;
    /** Content-free state for Android's existing protected service dump. */
    public String localReviewDiagnostics(){return "LocalReview phase="+localReviewPhase
        +" boundaries="+localReviewBoundaries+" validated="+localReviewValidated+" proposals="+localReviewProposals+localLexiconDiagnostics;}
    private helium314.keyboard.latin.ai.local.SpanishAccentIndex spanishAccents;
    /** Called exclusively by the serialized continuous-review worker. No IO on the IME thread. */
    private helium314.keyboard.latin.ai.local.SpanishAccentIndex spanishAccents() {
        if (spanishAccents == null) {
            try(java.io.Reader reader=new java.io.InputStreamReader(ime.getAssets().open("spanish-accents.tsv"),java.nio.charset.StandardCharsets.UTF_8)) {
                spanishAccents=helium314.keyboard.latin.ai.local.SpanishAccentIndex.read(reader);
            } catch(java.io.IOException unavailable) {
                spanishAccents=helium314.keyboard.latin.ai.local.SpanishAccentIndex.empty();
            }
        }
        return spanishAccents;
    }
    private void queueContinuous(EditorSnapshot base,String context){
        if(context.length()>512||base.start<context.length())return;
        if(continuousRunning){latestReview=new QueuedReview(base,context,anchor(base,context));return;}
        final helium314.keyboard.latin.DictionaryFacilitator dictionary=ime.getAiDictionary();
        if(dictionary==null||!dictionary.hasAtLeastOneInitializedMainDictionary()
            ||dictionary.hasAtLeastOneUninitializedMainDictionary())return;
        final helium314.keyboard.latin.ai.local.ContinuousReviewAnchor anchor=anchor(base,context);
        final helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon observed=personalLexicon();
        // Snapshot observed native spellings on the IME thread before worker submission.
        // Only configured dictionaries may confirm these candidates on the worker.
        final Collection<String> nativeWords=lexicon.nativeValidVocabulary();
        final Set<String> rejected=AiSettingsActivity.rejectedCorrections(ime);
        final boolean spanish="es-MX".equals(typingLanguage());
        final java.util.concurrent.atomic.AtomicReference<java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction>> found=
            new java.util.concurrent.atomic.AtomicReference<>(Collections.emptyList());
        continuousRunning=true;
        continuousSession.submit(cancel->{
            localReviewPhase="worker-running";
            final helium314.keyboard.latin.ai.local.SpanishAccentIndex accents=spanish?spanishAccents():null;
            long deadline=System.nanoTime()+100_000_000L;
            helium314.keyboard.latin.ai.local.LocalContextReviewer.Cancellation stop=()->cancel.cancelled()||System.nanoTime()>deadline;
            helium314.keyboard.latin.ai.local.BoundedDictionaryLexicon vocabulary=
                new helium314.keyboard.latin.ai.local.BoundedDictionaryLexicon(observed,dictionary::isValidSpellingWord,stop,word->accents==null?null:accents.get(word,dictionary::isPersonalSpellingWord));
            try{found.set(boundaryReviewer.review(context,vocabulary,rejected,stop));}
            finally{localReviewValidated=vocabulary.validationCount();localLexiconDiagnostics=vocabulary.diagnostics();}
            localReviewProposals=found.get().size();
            localReviewPhase=stop.cancelled()?"worker-budget-or-cancel":"worker-complete";
            for(helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction repair:found.get())
                if(repair.automaticAllowed)return ""; // Local repairs never wait for generation.
            // Only suggestions; native correction, explicit grammar and user-approved edits
            // retain sole responsibility for committing/reversing text.
            if(!stop.cancelled()) {
                java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> hybrid=
                    helium314.keyboard.latin.ai.local.HybridImeReview.propose(context,nativeWords,vocabulary,rejected,stop);
                if(!hybrid.isEmpty()){
                    java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> combined=
                        new ArrayList<>(found.get());
                    combined.addAll(hybrid);found.set(combined);
                }
            }

            return "";
        },(unused,error)->{
            continuousRunning=false;
            try {
            if(error!=null){localReviewPhase="worker-error-"+error.getClass().getSimpleName();return;}
            if(typingProtected()||!AiSettingsActivity.typingEnabled(ime)){localReviewPhase="delivery-protected";return;}
            CharSequence current=ime.getAiInputConnection().getTextBeforeCursor(2048,0);
            if(current==null||!anchorMatches(anchor,capture(),current.toString())){localReviewPhase="delivery-stale";return;}
            java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> safe=new ArrayList<>();
            for(helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction:found.get())
                if(!"local-model-explicit-choice".equals(correction.reason))safe.add(correction);
            if(safe.isEmpty()){if(!"worker-budget-or-cancel".equals(localReviewPhase))localReviewPhase="worker-empty";return;}
            pendingReviews.add(new PendingReview(anchor,safe));
            while(pendingReviews.size()>8)pendingReviews.removeFirst();
            // While composing, keep the verified result for the next boundary. Never finish or
            // recreate an active native composition just to apply a background result.
            if(!ime.hasAiComposition())applyPendingReview();else localReviewPhase="pending-composition";
            } finally {
                drainLatestReview();
            }
        },18000);
    }
    private void drainLatestReview(){
        QueuedReview latest=latestReview;latestReview=null;
        if(latest==null||typingProtected()||!AiSettingsActivity.typingEnabled(ime))return;
        CharSequence before=ime.getAiInputConnection().getTextBeforeCursor(2048,0);
        if(before!=null&&anchorMatches(latest.anchor,capture(),before.toString()))queueContinuous(latest.base,latest.context);
    }
    private boolean applyPendingReview(){
        if(typingProtected()||ime.hasAiComposition()||!AiSettingsActivity.typingEnabled(ime))return false;
        while(!pendingReviews.isEmpty()){
            PendingReview pending=pendingReviews.removeFirst();
            EditorSnapshot now=capture();CharSequence before=ime.getAiInputConnection().getTextBeforeCursor(2048,0);
            if(before==null||!anchorMatches(pending.anchor,now,before.toString()))continue;
            String current=before.toString();int baseOffset=now.start-current.length();
            for(helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction c:pending.corrections){
                if("local-model-explicit-choice".equals(c.reason))continue;
                int start=pending.anchor.start+c.start-baseOffset,end=pending.anchor.start+c.end-baseOffset;
                if(start<0||end>current.length()||!current.substring(start,end).equals(c.original))continue;
                if(AiSettingsActivity.rejectedCorrections(ime).contains(c.original+"→"+c.replacement))continue;
                helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction moved=
                    new helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction(start,end,c.original,c.replacement,c.reason,c.confidence,c.automaticAllowed);
                if(c.automaticAllowed){boolean applied=applyBoundary(now,current,moved);localReviewPhase=applied?"applied":"edit-rejected";return applied;}
                if(!offeredSpans.add(Objects.hash(pending.anchor.start+c.start,c.original,c.replacement)))continue;
                while(offeredSpans.size()>32)offeredSpans.remove(offeredSpans.iterator().next());
                offerContextCorrection(now,current,moved);
                localReviewPhase="suggestion-only";
                // One visible proposal per dependency anchor, never repeated inference per key.
                return false;
            }
        }
        return false;
    }

    private helium314.keyboard.latin.SuggestedWords nativeSuggestions;
    private static boolean spellingSource(helium314.keyboard.latin.dictionary.Dictionary dictionary) {
        if (dictionary == null) return false;
        // History and "do not autocorrect" UI flags are not spelling validation.
        // In particular UserHistoryDictionary.isValidWord deliberately returns false.
        return helium314.keyboard.latin.dictionary.Dictionary.TYPE_MAIN.equals(dictionary.mDictType)
            || helium314.keyboard.latin.dictionary.Dictionary.TYPE_USER.equals(dictionary.mDictType)
            || helium314.keyboard.latin.dictionary.Dictionary.TYPE_CONTACTS.equals(dictionary.mDictType)
            || helium314.keyboard.latin.dictionary.Dictionary.TYPE_APPS.equals(dictionary.mDictType);
    }
    public void onPredictions(helium314.keyboard.latin.SuggestedWords words,SuggestionStripView view) {
        if(!AiSettingsActivity.typingEnabled(ime)||typingProtected())return;
        if(!words.isPrediction()&&words.size()>0) {
            String typed=words.mTypedWordInfo==null?words.getWord(0):words.mTypedWordInfo.mWord;
            List<String> candidates=new ArrayList<>();
            Set<String> confirmed=new HashSet<>();
            for(int i=0;i<words.size();i++) {
                helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo info=words.getInfo(i);
                if(info.isKindOf(helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo.KIND_CORRECTION)
                        &&info.mSourceDict!=null) {
                    candidates.add(info.mWord);
                    if(spellingSource(info.mSourceDict))confirmed.add(info.mWord);
                }
            }
            boolean verified=words.mTypedWordValid&&words.mTypedWordInfo!=null
                &&spellingSource(words.mTypedWordInfo.mSourceDict);
            boolean checked=!words.mIsObsoleteSuggestions&&words.mTypedWordInfo!=null
                &&(!words.mTypedWordValid||verified);
            lexicon.record(typed,verified,candidates,checked);
            Map<String,Double> priors=new HashMap<>();
            // Use native ordering, which already combines lexical frequency and active languages.
            for(int i=0;i<candidates.size();i++)priors.put(candidates.get(i),.12/(i+1));
            lexicon.nativePriors(typed,priors);
            updateKeyGeometry();
            for(String word:confirmed)if(!word.equals(typed))lexicon.record(word,true,Collections.emptyList());
        }
        if(view==null||view.isAiActive())return;
        strip=view;nativeSuggestions=words;
        // Keep native candidates while a bounded word-boundary review is pending.
    }
    public helium314.keyboard.latin.SuggestedWords protectNativeSuggestions(helium314.keyboard.latin.SuggestedWords words){
        if(!AiSettingsActivity.typingEnabled(ime)||typingProtected()||!words.mWillAutoCorrect||words.isPrediction()
            ||words.mTypedWordInfo==null||words.size()<2)return words;
        // User-defined shortcuts retain their explicit native expansion policy.
        if(words.getInfo(1).isKindOf(helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo.KIND_SHORTCUT))return words;
        String typed=words.mTypedWordInfo.mWord,replacement=words.getWord(1);
        boolean veto=words.mTypedWordValid||personal.protectedWord(typed)||personal.rejected(typed,replacement,typingLanguage())
            ||!typed.matches("[\\p{Ll}\\p{M}]{2,48}")||!replacement.matches("[\\p{Ll}\\p{M}]{2,48}")
            ||AiSettingsActivity.rejectedCorrections(ime).contains(typed+"→"+replacement);
        if(!veto)return words;
        ArrayList<helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo> keep=new ArrayList<>();
        for(int i=0;i<words.size();i++)keep.add(words.getInfo(i));
        return new helium314.keyboard.latin.SuggestedWords(keep,words.mRawSuggestions,words.mTypedWordInfo,
            words.mTypedWordValid||personal.protectedWord(typed),false,words.mIsObsoleteSuggestions,words.mInputStyle,words.mSequenceNumber);
    }
    public void onNativeCorrectionReverted(String typed,String replacement){
        if(!AiSettingsActivity.typingEnabled(ime)||typingProtected()
            ||!typed.matches("[\\p{Ll}\\p{M}]{2,48}")||!replacement.matches("[\\p{Ll}\\p{M}]{2,48}"))return;
        CharSequence before=ime.getAiInputConnection().getTextBeforeCursor(512,0);
        if(before==null||SensitiveInputPolicy.sensitiveText(before))return;
        personal.reject(typed,replacement,typingLanguage());
        AiSettingsActivity.rejectCorrection(ime,typed+"→"+replacement);
    }
    private Object rankedKeyboard;
    private int styleBoundary=-1;
    private void updateKeyGeometry(){
        helium314.keyboard.keyboard.Keyboard keyboard=helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().getKeyboard();
        if(keyboard==null||keyboard==rankedKeyboard)return;
        Map<Character,double[]> positions=new HashMap<>();
        for(char key:"abcdefghijklmnopqrstuvwxyzñ ".toCharArray()){
            helium314.keyboard.keyboard.Key value=keyboard.getKey(key);
            if(value!=null)positions.put(key,new double[]{value.getX()+value.getWidth()/2.0,value.getY()+value.getHeight()/2.0,value.getWidth(),value.getHeight()});
        }
        lexicon.keyboard(positions);rankedKeyboard=keyboard;
    }
    private helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon personalLexicon(){
        final helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon base=lexicon.snapshot();
        final String language=typingLanguage();
        return new helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon(){
            public boolean preserved(String word){return personal.protectedWord(word);}
            public boolean spaceNeighbor(char c){return base.spaceNeighbor(c);}
            public boolean valid(String word){return personal.protectedWord(word)||base.valid(word);}
            public boolean knownInvalid(String word){return !personal.protectedWord(word)&&base.knownInvalid(word);}
            public List<String> candidates(String word){
                List<String> normalized=new ArrayList<>();
                for(String candidate:base.candidates(word))normalized.add(candidate.toLowerCase(Locale.ROOT));
                return normalized;
            }
            public double prior(String source,String candidate){return base.prior(source,candidate);}
            public double keyDistance(char a,char b){return base.keyDistance(a,b);}
            public double personalPreference(String source,String candidate){return personal.preference(source,candidate,language);}
            public boolean rejected(String source,String candidate){return personal.rejected(source,candidate,language);}
        };
    }
    /** Reorders existing next-word predictions only. Never generates content or enables auto-commit. */
    public helium314.keyboard.latin.SuggestedWords rankStylePredictions(helium314.keyboard.latin.SuggestedWords words){
        if(!AiSettingsActivity.styleEnabled(ime)||typingProtected()||!words.isPrediction()||words.mIsObsoleteSuggestions)return words;
        CharSequence context=ime.getAiInputConnection().getTextBeforeCursor(256,0);
        if(context==null||SensitiveInputPolicy.sensitiveText(context))return words;
        final Map<String,Long> profile=personal.styleSnapshot();
        String detected=AiSettingsActivity.styleTone(ime);
        if("auto".equals(detected))detected=helium314.keyboard.latin.ai.local.PersonalStyleProfile.preferredRegister(context.toString(),profile);
        final String register=detected;
        ArrayList<helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo> ranked=new ArrayList<>();
        final Map<helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo,Double> scores=new IdentityHashMap<>();
        for(int i=0;i<words.size();i++){
            helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo word=words.getInfo(i);
            if(!word.isKindOf(helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo.KIND_PREDICTION))return words;
            ranked.add(word);scores.put(word,-i*.03+helium314.keyboard.latin.ai.local.PersonalStyleProfile.preference(word.mWord,register,profile,context.toString().trim().isEmpty())
                +(personal.protectedWord(word.mWord)?.06:0));
        }
        java.util.regex.Matcher previous=java.util.regex.Pattern.compile("([\\p{L}\\p{M}]{1,32})[ \\t]+$").matcher(context);
        if(previous.find()){
            List<String> learned=personal.predict(previous.group(1),typingLanguage(),3);
            for(int i=0;i<learned.size();i++){
                String text=learned.get(i);helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo found=null;
                for(helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo item:ranked)if(item.mWord.equals(text)){found=item;break;}
                if(found==null){found=new helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo(text,"",0,
                    helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo.KIND_PREDICTION,
                    helium314.keyboard.latin.dictionary.Dictionary.DICTIONARY_HARDCODED,-1,-1);ranked.add(found);}
                scores.put(found,1.0-i*.1);
            }
        }
        ranked.sort((a,b)->Double.compare(scores.get(b),scores.get(a)));
        return new helium314.keyboard.latin.SuggestedWords(ranked,words.mRawSuggestions,words.mTypedWordInfo,words.mTypedWordValid,words.mWillAutoCorrect,words.mIsObsoleteSuggestions,words.mInputStyle,words.mSequenceNumber);
    }
    private int transitionCursor=-1;
    private String transitionPair="";
    private void observePersonalTransition(String context,int cursor){
        if(!AiSettingsActivity.styleEnabled(ime)||typingProtected()||SensitiveInputPolicy.sensitiveText(context))return;
        java.util.regex.Matcher pair=java.util.regex.Pattern.compile("([\\p{L}\\p{M}]{1,32})[ \\t]+([\\p{L}\\p{M}]{1,32})[ \\t]+$").matcher(context);
        if(!pair.find())return;
        String key=pair.group(1)+"→"+pair.group(2);
        if(transitionCursor==cursor&&transitionPair.equals(key))return;
        transitionCursor=cursor;transitionPair=key;
        personal.observeTransition(pair.group(1),pair.group(2),typingLanguage());
    }
    private void observeCompletedStyle(String context,int cursor){
        if(!AiSettingsActivity.styleEnabled(ime)||cursor==styleBoundary)return;
        String sentence=context.trim();if(sentence.isEmpty()||".!?…".indexOf(sentence.charAt(sentence.length()-1))<0)return;
        int contentEnd=sentence.length();
        while(contentEnd>0&&".!?…".indexOf(sentence.charAt(contentEnd-1))>=0)contentEnd--;
        if(contentEnd==0)return;
        int start=-1;
        for(int i=0;i<contentEnd;i++)if(".!?".indexOf(sentence.charAt(i))>=0||sentence.charAt(i)==10)start=i;
        sentence=sentence.substring(start+1).trim();
        if(sentence.isEmpty())return;
        personal.observeStyle(sentence,typingLanguage(),start<0);styleBoundary=cursor;
    }

    private void reviewLocal() {
        if(typingProtected()||!AiSettingsActivity.typingEnabled(ime)||ime.hasAiComposition())return;
        EditorSnapshot base=capture();if(base==null||base.start!=base.end)return;
        CharSequence before=ime.getAiInputConnection().getTextBeforeCursor(512,0);
        if(before==null||SensitiveInputPolicy.sensitiveText(before)||base.start!=before.length())return;
        queueContinuous(base,before.toString());
    }
    /** A contextual candidate is never committed by native word insertion, including stale taps. */
    public static final class ContextSuggestion extends helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo {
        final AiKeyboardAssistant owner;final EditorSnapshot base;final String context;
        final helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction;
        ContextSuggestion(AiKeyboardAssistant owner,EditorSnapshot base,String context,
                helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction){
            super(correction.original+" → "+correction.replacement,"",0,KIND_CORRECTION,helium314.keyboard.latin.dictionary.Dictionary.DICTIONARY_HARDCODED,-1,-1);
            this.owner=owner;this.base=base;this.context=context;this.correction=correction;
        }
    }
    private void offerContextCorrection(EditorSnapshot base,String context,
            helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction){
        if(strip!=null&&strip.isAiActive())return;
        ArrayList<helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo> candidates=new ArrayList<>();
        candidates.add(new ContextSuggestion(this,base,context,correction));
        if(nativeSuggestions!=null&&nativeSuggestions.isPrediction())for(int i=0;i<nativeSuggestions.size()&&candidates.size()<18;i++)
            if(nativeSuggestions.getInfo(i).isKindOf(helium314.keyboard.latin.SuggestedWords.SuggestedWordInfo.KIND_PREDICTION))candidates.add(nativeSuggestions.getInfo(i));
        ime.showAiContextSuggestions(new helium314.keyboard.latin.SuggestedWords(candidates,null,null,
            true,false,false,helium314.keyboard.latin.SuggestedWords.INPUT_STYLE_PREDICTION,
            nativeSuggestions==null?0:nativeSuggestions.mSequenceNumber));
    }
    public void acceptContextSuggestion(ContextSuggestion suggestion){
        if(suggestion.owner!=this||"local-model-explicit-choice".equals(suggestion.correction.reason))return;
        if(applyBoundary(suggestion.base,suggestion.context,suggestion.correction))
            personal.accept(suggestion.correction.original.toLowerCase(Locale.ROOT),
                suggestion.correction.replacement.toLowerCase(Locale.ROOT),typingLanguage());
    }
    private boolean applyBoundary(EditorSnapshot base,String context,
            helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction){
        if(typingProtected()||!AiSettingsActivity.typingEnabled(ime)||ime.hasAiComposition()||!base.matches(capture())
            ||(strip!=null&&strip.isAiActive()))return false;
        CharSequence latest=ime.getAiInputConnection().getTextBeforeCursor(context.length(),InputConnection.GET_TEXT_WITH_STYLES);
        if(latest==null||!context.contentEquals(latest))return false;
        CharSequence original=SpannedString.valueOf(latest.subSequence(correction.start,correction.end));
        // Preserve character styling and restore the original spans exactly on Undo. Native
        // suggestion/composing spans must not survive changed text.
        android.text.SpannableString replacement=new android.text.SpannableString(correction.replacement);
        if(original instanceof android.text.Spanned){
            android.text.Spanned styled=(android.text.Spanned)original;
            for(android.text.style.CharacterStyle span:styled.getSpans(0,styled.length(),android.text.style.CharacterStyle.class)){
                int flags=styled.getSpanFlags(span);
                if(span instanceof android.text.style.SuggestionSpan||(flags&android.text.Spanned.SPAN_COMPOSING)!=0)continue;
                int left=Math.max(0,Math.min(replacement.length(),styled.getSpanStart(span)));
                int right=styled.getSpanEnd(span)==styled.length()?replacement.length():Math.min(replacement.length(),styled.getSpanEnd(span));
                if(right>left)replacement.setSpan(android.text.style.CharacterStyle.wrap(span),left,right,flags);
            }
        }
        int offset=base.start-context.length();
        if(offset<0||!automaticEdits.applySpan(base,offset+correction.start,offset+correction.end,original,replacement,target(original)))return false;
        automaticOriginal=correction.original;automaticLanguage=typingLanguage();automaticReplacement=correction.replacement;
        automaticAfter=capture();
        CharSequence after=ime.getAiInputConnection().getTextBeforeCursor(2048,0);
        automaticContext=after==null?"":after.toString();
        invalidateContinuous();
        localSession.cancel();main.removeCallbacks(localDebounce);localBase=null;localCorrection=null;
        return true;
    }
    private void applyLocal() {
        if(localBase==null||localCorrection==null||!localBase.matches(capture())){show("El texto cambió","Cerrar");return;}
        CharSequence latest=ime.getCurrentInputConnection().getTextBeforeCursor(512,InputConnection.GET_TEXT_WITH_STYLES);
        if(latest==null||!localContext.contentEquals(latest)){show("El contexto cambió","Cerrar");return;}
        CharSequence original=SpannedString.valueOf(latest.subSequence(localCorrection.start,localCorrection.end));String replacement=localCorrection.replacement;
        if(edits.applySpan(localBase,localOffset+localCorrection.start,localOffset+localCorrection.end,original,replacement,target(original))) {
            personal.accept(localCorrection.original,replacement,typingLanguage());
            undoText=replacement;localCorrection=null;localBase=null;show("Corrección aplicada","Deshacer","Cerrar");
        } else show("El editor rechazó la corrección","Cerrar");
    }

    private final helium314.keyboard.latin.ai.local.LocalContextReviewer boundaryReviewer = new helium314.keyboard.latin.ai.local.LocalContextReviewer();
    private final AiEditTransaction automaticEdits = new AiEditTransaction();
    private EditorSnapshot automaticAfter;
    private String automaticContext = "", automaticReplacement = "";
    private void clearAutomaticUndo() {
        automaticEdits.clear(); automaticAfter=null;
        automaticContext=""; automaticReplacement=""; automaticOriginal=""; automaticLanguage="";
    }

    /** Runs only at an IME word boundary, after native autocorrection; no network/dictionary IO. */
    public void onWordBoundary() {
        localReviewBoundaries++;
        scheduleAutomaticGemini();
        if(!AiSettingsActivity.typingEnabled(ime)){localReviewPhase="typing-disabled";return;}
        if(typingProtected()){localReviewPhase="field-protected";return;}
        if(strip!=null&&strip.isAiActive()){localReviewPhase="strip-active";return;}
        if(ime.getAiInputConnection().hasSlowInputConnection()){localReviewPhase="slow-editor";return;}
        final helium314.keyboard.latin.DictionaryFacilitator ready=ime.getAiDictionary();
        if(ready==null||!ready.hasAtLeastOneInitializedMainDictionary()
                ||ready.hasAtLeastOneUninitializedMainDictionary()){localReviewPhase="dictionary-unavailable";return;}
        if(applyPendingReview())return;
        EditorSnapshot base=capture();
        if(base==null||base.start!=base.end||base.start<0
                ||ime.getAiInputConnection().hasSlowInputConnection()){localReviewPhase="snapshot-unavailable";return;}
        CharSequence before=ime.getAiInputConnection().getTextBeforeCursor(2048,InputConnection.GET_TEXT_WITH_STYLES);
        if(before==null||before.length()==0||base.start!=before.length()){localReviewPhase="context-incomplete";return;}
        if(SensitiveInputPolicy.sensitiveText(before)){localReviewPhase="context-protected";return;}
        int windowStart=0;
        if(before.length()>512){
            String complete=before.toString();
            // Only start after a complete sentence/line whose prefix is known. Unbalanced
            // quoting/code cannot be inferred from a truncated window, so abstain.
            if(complete.matches("(?s).*[\\\"'`«»“”].*"))return;
            java.util.regex.Matcher boundary=java.util.regex.Pattern.compile("[.!?\\n]\\s+").matcher(complete);
            while(boundary.find())if(complete.length()-boundary.end()<=512){windowStart=boundary.end();break;}
            if(windowStart==0)return;
            before=before.subSequence(windowStart,before.length());
        }
        String context=before.toString();
        int offset=base.start-context.length();
        if(offset<0)return;
        observePersonalTransition(context,base.start);
        observeCompletedStyle(context,base.start);
        localReviewPhase="queued";
        queueContinuous(base,context);
        final long deadline=localReviewTime.getAsLong()+8_000_000L;
        java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> corrections=
            boundaryReviewer.review(
                context,personalLexicon(),AiSettingsActivity.rejectedCorrections(ime),
                ()->localReviewTime.getAsLong()>deadline);
        if(localReviewTime.getAsLong()>deadline)return;
        java.util.regex.Matcher last=java.util.regex.Pattern.compile("([\\p{Ll}\\p{M}]{2,48})[ \\t.,!?;:]+$").matcher(context);
        if(last.find()&&(last.start()==0||Character.isWhitespace(context.charAt(last.start()-1)))){
            String typed=last.group(1);
            helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon known=personalLexicon();
            String replacement=known.knownInvalid(typed)?personal.automatic(typed,typingLanguage(),known.valid(typed)):null;
            if(replacement!=null&&boundaryReviewer.allowsPersonal(context,last.start(1),last.end(1),replacement,AiSettingsActivity.rejectedCorrections(ime))){
                java.util.List<helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction> all=new java.util.ArrayList<>();
                all.add(new helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction(last.start(1),last.end(1),typed,replacement,"personal-explicit-evidence",.99,true));
                all.addAll(corrections);corrections=all;
            }
        }
        if(localReviewTime.getAsLong()>deadline)return;
        final helium314.keyboard.latin.ai.local.LocalContextReviewer.Lexicon observed=personalLexicon();
        for(helium314.keyboard.latin.ai.local.LocalContextReviewer.Correction correction:corrections) {
            if(!correction.automaticAllowed)continue;
            // Only motor/dictionary corrections require observed lexical proof. A bounded
            // explicit grammar rule can safely transform an otherwise valid source word
            // (e.g. "voy haber si" -> "voy a ver si") after the dictionary readiness gate.
            final boolean motorEdit="motor-error-native-context-ranking".equals(correction.reason)
                    ||"sentence-initial-dictionary-candidate".equals(correction.reason)
                    ||"dictionary-boundary-segmentation".equals(correction.reason)
                    ||"personal-explicit-evidence".equals(correction.reason);
            if(motorEdit) {
                String source=correction.original.toLowerCase(Locale.ROOT);
                if(!observed.valid(source)&&!observed.knownInvalid(source))continue;
            }
            applyBoundary(base,context,correction);
            return; // One confirmed transaction per boundary; never race native composition.
        }
    }

    public boolean undoAutomaticOnBackspace() {
        if(!automaticEdits.hasUndo())return false;
        CharSequence before=ime.getCurrentInputConnection()==null?null:ime.getCurrentInputConnection().getTextBeforeCursor(2048,0);
        boolean valid=!privateField()&&automaticAfter!=null&&automaticAfter.matches(capture())
            &&before!=null&&automaticContext.contentEquals(before);
        boolean undone=valid&&automaticEdits.undo(target(automaticReplacement));
        if(undone&&!automaticOriginal.isEmpty()){
            personal.reject(automaticOriginal,automaticReplacement,automaticLanguage);
            AiSettingsActivity.rejectCorrection(ime,automaticOriginal+"→"+automaticReplacement);
        }
        invalidateContinuous();clearAutomaticUndo();
        return undone;
    }


    private EditorSnapshot capture() {
        InputConnection ic=ime.getCurrentInputConnection(); EditorInfo info=ime.getCurrentInputEditorInfo();
        if(ic==null||info==null)return null;
        int start=ime.getAiInputConnection().getExpectedSelectionStart(),end=ime.getAiInputConnection().getExpectedSelectionEnd();
        CharSequence raw=ic.getSelectedText(InputConnection.GET_TEXT_WITH_STYLES);
        if(raw==null&&start==end)raw="";
        return new EditorSnapshot(ic,info.packageName,info.fieldId,generation,revision,start,end,
            raw==null?null:SpannedString.valueOf(raw));
    }
    private boolean replace(int start,int end,CharSequence expected,CharSequence replacement) {
        ownEdit=true;
        try {
            boolean accepted=ime.applyAiReplacement(start,end,expected,replacement);
            if(accepted)revision++;
            return accepted;
        } finally {ownEdit=false;}
    }
    private AiEditTransaction.Target target(CharSequence expected) {
        return new AiEditTransaction.Target() {
            public EditorSnapshot capture(){return AiKeyboardAssistant.this.capture();}
            public boolean replace(int start,int end,CharSequence value){return AiKeyboardAssistant.this.replace(start,end,expected,value);}
        };
    }
    private void copy(String label,String value) {
        ClipboardManager manager=(ClipboardManager)ime.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
        if(manager==null||value==null||value.isEmpty())return;
        ClipData clip=ClipData.newPlainText(label,value);
        if(Build.VERSION.SDK_INT>=24&&SensitiveInputPolicy.sensitiveText(value)) {
            PersistableBundle extras=new PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);clip.getDescription().setExtras(extras);
        }
        manager.setPrimaryClip(clip);
    }
    private void fullReview() {
        if(review.result().isEmpty()||review.snapshot()==null||!review.snapshot().matches(capture())) {show("La selección cambió","Cerrar");return;}
        android.content.Context dialogContext=AiMenuTheme.expressiveContext(ime);
        AiMenuTheme aiTheme=AiMenuTheme.resolve(ime);
        ScrollView scroll=new ScrollView(dialogContext);TextView text=new TextView(dialogContext);
        scroll.setBackgroundColor(aiTheme.surface);text.setTextColor(aiTheme.onSurface);
        text.setTextSize(18);
        text.setText((review.meaningRisk()?"Revisa cambios en cifras o negaciones.\n\n":"")+review.result());
        text.setTextIsSelectable(true);int pad=(int)(16*ime.getResources().getDisplayMetrics().density);text.setPadding(pad,pad,pad,pad);scroll.addView(text);
        final AlertDialog dialog=new com.google.android.material.dialog.MaterialAlertDialogBuilder(dialogContext)
            .setTitle(!review.complete()?"Resultado incompleto":review.meaningRisk()?"Revisa cifras, negaciones y significado":"Resultado")
            .setView(scroll)
            .setPositiveButton("Aplicar",(d,w)->{if(!privateField()&&review.reviewed(capture()))onAction("Usar",strip);})
            .setNeutralButton("Copiar",(d,w)->{copy("Respuesta IA",review.result());reset(false);})
            .setNegativeButton("Cancelar",(d,w)->reset(false)).setOnCancelListener(d->reset(false)).create();
        reviewDialog=dialog;
        dialog.setOnDismissListener(d->{if(reviewDialog==dialog)reviewDialog=null;});
        WindowManager.LayoutParams params=dialog.getWindow().getAttributes();
        params.token=ime.getWindow().getWindow().getDecorView().getWindowToken();params.type=WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG;
        dialog.getWindow().setAttributes(params);dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM|WindowManager.LayoutParams.FLAG_SECURE);
        try {dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(review.complete());aiTheme.styleDialog(dialog);}catch(WindowManager.BadTokenException e){reviewDialog=null;show("No se pudo abrir la revisión","Cancelar");}
    }

    public AiKeyboardAssistant(LatinIME ime) { this(ime,System::nanoTime); }
    /** Injectable monotonic work clock keeps dictionary/transaction tests independent of CI scheduling. */
    public AiKeyboardAssistant(LatinIME ime,java.util.function.LongSupplier workClock) {
        this.ime=ime;localReviewTime=Objects.requireNonNull(workClock);
        personal=helium314.keyboard.latin.ai.local.PersonalTypingStore.get(ime);
        smartDictation=new helium314.keyboard.latin.ai.dictation.SmartDictationController(ime,new helium314.keyboard.latin.ai.dictation.SmartDictationController.Host(){
            public EditorSnapshot capture(){return AiKeyboardAssistant.this.capture();}
            public boolean protectedField(){return privateField()||ime.hasAiComposition();}
            public boolean apply(EditorSnapshot base,String original,String value){
                if(privateField()||!base.matches(AiKeyboardAssistant.this.capture()))return false;
                if(base.hasSelection()||original.isEmpty())return finishAutomatic(base,value);
                CharSequence current=ime.getCurrentInputConnection().getTextBeforeCursor(original.length()+1,0);
                CharSequence after=ime.getCurrentInputConnection().getTextAfterCursor(1,0);
                if(current==null||!original.contentEquals(current)||after==null||after.length()!=0)return false;
                if(!automaticEdits.applySpan(base,base.start-original.length(),base.start,original,value,target(original)))return false;
                automaticOriginal="";automaticLanguage="";automaticReplacement=value;automaticAfter=AiKeyboardAssistant.this.capture();
                CharSequence context=ime.getAiInputConnection().getTextBeforeCursor(2048,0);automaticContext=context==null?"":context.toString();return true;
            }
            public void status(String message){
                if ("Escuchando…".equals(message) && strip!=null) strip.showVoiceSpectrum();
                else show(message, "Cancelar");
            }
            public void spectrum(float[] levels){if(strip!=null)strip.updateVoiceSpectrum(levels);}
            public void mount(helium314.keyboard.latin.ai.dictation.DictationPanel panel){ime.showInternalInputPanel(panel);}
            public void dismiss(helium314.keyboard.latin.ai.dictation.DictationPanel panel){if(helium314.keyboard.keyboard.KeyboardSwitcher.getInstance().getInternalInputPanel()==panel)ime.closeInternalInputPanel();}
            public void literal(){startLocalDictation(false);}
            public void settings(){launch(new Intent(ime,AiSettingsActivity.class).putExtra("section","voice"));}
        });
    }

    private void show(String... choices) {
        if (strip != null) strip.setAiChoices(choices);
    }
    private boolean privateField() {
        EditorInfo editor = ime.getCurrentInputEditorInfo();
        android.app.KeyguardManager lock=(android.app.KeyguardManager)ime.getSystemService(android.content.Context.KEYGUARD_SERVICE);
        return (lock!=null&&lock.isKeyguardLocked()) || editor == null
            || ime.getPackageName().equals(editor.packageName)
            || SensitiveInputPolicy.protectedEditor(editor.inputType, editor.imeOptions,
            helium314.keyboard.latin.settings.Settings.getValues().mIncognitoModeEnabled,
            AiSettingsActivity.excludedApp(ime, editor.packageName));
    }
    private boolean typingProtected(){
        EditorInfo editor=ime.getCurrentInputEditorInfo();
        return privateField()||editor==null||"com.termux".equals(editor.packageName)
            ||(editor.inputType&InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)!=0;
    }
    private String currentSelection() {
        InputConnection ic = ime.getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence value = ic.getSelectedText(0);
        if (value == null) return "";
        return value.toString();
    }
    public void onNewEditor() { invalidateContinuous();offeredSpans.clear();examinedSources.clear();reset(true); }
    private void reset(boolean forgetWords) {
        if(smartDictation!=null)smartDictation.cancel();
        cancelAutomaticGemini();
        clearAutomaticUndo();
        generation++; revision++;dictationTicket=-1;dictation.cancel();dictationBase=null;if(speech!=null){speech.close();speech=null;} session.cancel();localSession.cancel();main.removeCallbacks(localDebounce);localBase=null;localCorrection=null;localOriginal=null;localContext="";if(forgetWords){transitionCursor=-1;transitionPair="";lexicon.clear();rankedKeyboard=null;styleBoundary=-1;nativeSuggestions=null;}review.clear();edits.clear();undoText="";pendingAction="";tone="";
        if(reviewDialog!=null){AlertDialog old=reviewDialog;reviewDialog=null;old.dismiss();}
        selected = ""; proposed = ""; address = ""; phone = ""; clabe = ""; email = "";
        if (strip != null) strip.closeAiChoices();
        strip = null;
    }
    public void close() { onNewEditor(); if(smartDictation!=null)smartDictation.close(); session.close();automaticGemini.close();localSession.close();continuousSession.close(); }
    public void onUserInput() { invalidateContinuous();reset(false); }
    public void onUserInput(boolean backspace) {
        if(backspace){invalidateContinuous();if(automaticEdits.hasUndo())return;}
        reset(false);
    }
    public void onSelectionChanged(int start,int end,int composingStart,int composingEnd) {
        // Some editors restart composition on the corrected word before the next key.
        // Preserve undo only while editor identity, range and the exact prefix still match.
        if (!ownEdit && automaticAfter != null && composingStart >= 0 && composingEnd >= composingStart) {
            android.view.inputmethod.InputConnection ic = ime.getCurrentInputConnection();
            CharSequence prefix = ic == null ? null : ic.getTextBeforeCursor(2048, 0);
            if (composingStart < start - automaticReplacement.length() || composingEnd > start
                    || prefix == null || !automaticContext.contentEquals(prefix)
                    || !automaticAfter.matches(capture())) clearAutomaticUndo();
        }
        onSelectionChanged(start,end);
    }
    public void onSelectionChanged(int start, int end) {
        if(!ownEdit&&smartDictation!=null)smartDictation.editorChanged();
        if(ownEdit)return;
        // Selection movement is not an append. Normal selection notifications at the expected
        // insertion cursor are allowed; the full dependency prefix is still checked on delivery.
        if(start!=end)invalidateContinuous();
        // Moving to another insertion point cancels an in-flight background review.
        if(start!=end||start!=ime.getAiInputConnection().getExpectedSelectionStart())cancelAutomaticGemini();
        if(automaticEdits.hasUndo()&&(automaticAfter==null||!automaticAfter.matches(capture())
                ||start!=automaticAfter.start||end!=automaticAfter.end))clearAutomaticUndo();
        if(dictationBase!=null&&(start!=dictationBase.start||end!=dictationBase.end)){reset(false);return;}
        if(localBase!=null&&(start!=localBase.start||end!=localBase.end)){reset(false);return;}
        if(edits.hasUndo()) {
            EditorSnapshot now=capture();if(now==null||start!=now.start||end!=now.end){onNewEditor();return;}
        }
        if (!selected.isEmpty() && (start != selectionStart || end != selectionEnd)) onNewEditor();
    }
    private helium314.keyboard.latin.ai.panels.PanelHost panelHost(){
        final InputConnection editor=ime.getCurrentInputConnection();final EditorInfo info=ime.getCurrentInputEditorInfo();
        final int start=ime.getAiInputConnection().getExpectedSelectionStart(),end=ime.getAiInputConnection().getExpectedSelectionEnd();
        final String packageId=info==null?null:info.packageName;
        final int fieldId=info==null?-1:info.fieldId,inputType=info==null?0:info.inputType,options=info==null?0:info.imeOptions;
        final CharSequence before=editor==null?null:editor.getTextBeforeCursor(512,0),selectedText=editor==null?null:editor.getSelectedText(0);
        final Object token=new Object();
        return new helium314.keyboard.latin.ai.panels.PanelHost(){
            public Object editorToken(){
                InputConnection current=ime.getCurrentInputConnection();
                EditorInfo currentInfo=ime.getCurrentInputEditorInfo();
                if(editor==null||info==null||current!=editor||currentInfo==null||!Objects.equals(packageId,currentInfo.packageName)
                    ||fieldId!=currentInfo.fieldId||inputType!=currentInfo.inputType||options!=currentInfo.imeOptions
                    ||start!=ime.getAiInputConnection().getExpectedSelectionStart()||end!=ime.getAiInputConnection().getExpectedSelectionEnd())return null;
                CharSequence currentBefore=current.getTextBeforeCursor(512,0),currentSelected=current.getSelectedText(0);
                return Objects.equals(before==null?null:before.toString(),currentBefore==null?null:currentBefore.toString())
                    &&Objects.equals(selectedText==null?null:selectedText.toString(),currentSelected==null?null:currentSelected.toString())?token:null;
            }
            public boolean canUseNetwork(){return !typingProtected()&&AiSettingsActivity.networkAllowed(ime);}
            public boolean commitText(String text){
                if(editorToken()!=token||privateField())return false;
                EditorSnapshot current=capture();return current!=null&&finishAutomatic(current,text);
            }
            public void closePanel(){ime.closeInternalInputPanel();}
        };
    }
    public void onAction(String action, SuggestionStripView view) {
        cancelAutomaticGemini();
        invalidateContinuous();
        strip = view;
        if("GIF".equals(action)){ime.showGifPanel();return;}
        if("Traducir en vivo".equals(action)){if(!typingProtected())ime.showInternalInputPanel(new helium314.keyboard.latin.ai.panels.TranslationPanel(ime,panelHost()));return;}
        if("Escritura a mano".equals(action)){if(!privateField())ime.showInternalInputPanel(new helium314.keyboard.latin.ai.handwriting.HandwritingPanel(ime,panelHost()));return;}
        if ("MicCancel".equals(action)) { reset(false); return; }
        if ("MicUp".equals(action)) {
            if (smartDictation.active()) smartDictation.finishCapture();
            else if (speech != null && dictation.stop(dictationTicket)) {
                show("Procesando…", "Cancelar");
                speech.stop();
            }
            return;
        }
        if ("MicDown".equals(action)) {
            if (privateField()) { show("Campo protegido", "Cerrar"); return; }
            ime.finishCompositionForVoice();
            reset(false);
            strip = view;
            if (AiSettingsActivity.intelligentDictation(ime)) smartDictation.startHeld();
            else startLocalDictation(AiSettingsActivity.polishLocal(ime));
            return;
        }
        if("Dictado".equals(action)){
            if(privateField()){show("Dictado no disponible en campos protegidos","Cerrar");return;}
            ime.finishCompositionForVoice();
            if(dictation.state()==helium314.keyboard.latin.ai.dictation.DictationSession.State.RECORDING){
                if (speech != null && dictation.stop(dictationTicket)) {
                    show("Procesando en el dispositivo…", "Cancelar");
                    speech.stop();
                }
                return;
            }
            if(smartDictation!=null&&smartDictation.active()){smartDictation.cancel();return;}
            reset(false);strip=view;if(AiSettingsActivity.intelligentDictation(ime))smartDictation.start(false);else startLocalDictation(AiSettingsActivity.polishLocal(ime));return;
        }
        if("Configurar voz local".equals(action)){launch(new Intent(ime,AiSettingsActivity.class).putExtra("section","voice"));return;}
        if("Dictado local".equals(action)){startLocalDictation(false);return;}
        if ("Detener dictado".equals(action)) {
            if (speech != null && dictation.stop(dictationTicket)) {
                show("Procesando en el dispositivo…", "Cancelar");
                speech.stop();
            }
            return;
        }
        if ("IA".equals(action)) {
            reset(false);strip=view;
            boolean restricted = privateField();
            boolean selection = !restricted && !currentSelection().isEmpty();
            boolean configured = !restricted && AiSettingsActivity.networkAllowed(ime)
                    && !AiSettingsActivity.readKey(ime).isEmpty();
            ime.showInternalInputPanel(new helium314.keyboard.latin.ai.panels.WritingToolsPanel(
                    ime, selection, configured, restricted, choice -> {
                        ime.closeInternalInputPanel();
                        onAction(choice, view);
                    }));
            return;
        }
        if ("Cerrar".equals(action) || "Cancelar".equals(action)) {
            onNewEditor();
            return;
        }
        if ("Configurar".equals(action)) {
            Intent i = new Intent(ime, AiSettingsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ime.startActivity(i);
            return;
        }
        if (privateField()) {
            show("IA no disponible en campos protegidos", "Cerrar");
            return;
        }
        if(!AiSettingsActivity.isEnabled(ime)){show("Activa las acciones manuales en IA · Avanzado","Configurar","Cerrar");return;}
        if("Aplicar corrección".equals(action)){applyLocal();return;}
        if("Rechazar corrección".equals(action)){if(localCorrection!=null){
            personal.reject(localCorrection.original,localCorrection.replacement,typingLanguage());
            AiSettingsActivity.rejectCorrection(ime,localCorrection.original+"→"+localCorrection.replacement);
        }reset(false);return;}
        if("Revisar resultado".equals(action)){fullReview();return;}
        if("Deshacer".equals(action)) {
            if(edits.undo(target(undoText))){undoText="";show("Cambio deshecho","Cerrar");}
            else show("Ya no es seguro deshacer","Cerrar");return;
        }
        if ("Usar".equals(action)) {
            EditorSnapshot now=capture();
            if(!review.canApply(now)){show("Revisa el resultado y conserva la selección","Revisar resultado","Cancelar");return;}
            String replacement=review.result();EditorSnapshot original=review.snapshot();
            if(!finishAutomatic(original,replacement))return;
            undoText=replacement;selected="";proposed="";review.clear();dictation.cancel();dictationBase=null;
            if(strip!=null)strip.closeAiChoices();return;
        }
        if ("Copiar resultado".equals(action)) {
            if(!review.result().isEmpty()){copy("Respuesta IA",review.result());show("Resultado copiado","Revisar resultado","Cancelar");}return;
        }
        if(action.startsWith("Tono: ")){tone=action.substring(6);show("Enviar a IA","Cambiar tono","Cancelar");return;}
        if("Cambiar tono".equals(action)){show("Tono: Professional","Tono: Casual","Tono: Friendly","Tono: Formal","Tono: Direct","Tono: Concise","Tono: Persuasive","Tono: Consultative","Cancelar");return;}
        if("Español México".equals(action)||"English US".equals(action)){language="Español México".equals(action)?"es-MX":"en-US";requestGemini(pendingAction);return;}
        if("Enviar a IA".equals(action)){if(operation(pendingAction)!=null)requestGemini(pendingAction);return;}
        if (operation(action) != null) {
            pendingAction=action;
            if("Traducir".equals(action))show("Español México","English US","Cancelar");
            else requestGemini(action);
            return;
        }
        if (strip != null && action.startsWith("IA no")) strip.closeAiChoices();
    }

    private void launch(Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { ime.startActivity(intent); }
        catch (Exception e) { show("No hay aplicación compatible", "Cerrar"); }
    }
    private static helium314.keyboard.latin.ai.provider.GeminiOperation operation(String action) {
        switch (action) {
            case "Corregir": return helium314.keyboard.latin.ai.provider.GeminiOperation.SPELLING;
            case "Gramática": return helium314.keyboard.latin.ai.provider.GeminiOperation.GRAMMAR;
            case "Reescribir": return helium314.keyboard.latin.ai.provider.GeminiOperation.REWRITE;
            case "Resumir": return helium314.keyboard.latin.ai.provider.GeminiOperation.SUMMARIZE;
            case "Traducir": return helium314.keyboard.latin.ai.provider.GeminiOperation.TRANSLATE;
            case "Acortar": return helium314.keyboard.latin.ai.provider.GeminiOperation.SHORTEN;
            case "Expandir": return helium314.keyboard.latin.ai.provider.GeminiOperation.EXPAND;
            case "Claridad": return helium314.keyboard.latin.ai.provider.GeminiOperation.CLARITY;
            case "Respuesta": return helium314.keyboard.latin.ai.provider.GeminiOperation.REPLY;
            default: return null;
        }
    }
    private static String providerError(Exception error){
        if(error instanceof helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException){
            helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException failure=(helium314.keyboard.latin.ai.provider.GeminiProvider.ProviderException)error;
            switch(failure.error){
                case RATE_LIMITED:return "Cuota o límite de IA alcanzado; reintenta después";
                case UNAUTHORIZED:case FORBIDDEN:case NO_KEY:return "Revisa la clave y sus permisos en Configurar";
                case MODEL_UNAVAILABLE:return "Modelo no disponible; elige otro en Configurar";
                case OFFLINE:return "Sin conexión; la escritura local sigue disponible";
                case TIMEOUT:return "IA tardó demasiado; solicitud cancelada";
                case SAFETY_BLOCKED:return "El proveedor no devolvió un resultado utilizable";
                case SENSITIVE_INPUT:return "Texto sensible: no se envía a IA";
                default:return "IA no pudo completar la solicitud ("+failure.error+")";
            }
        }
        return "No fue posible procesar la solicitud";
    }
    private void requestGemini(String action) {
        final String text = currentSelection();
        EditorInfo info = ime.getCurrentInputEditorInfo();
        if (!AiSettingsActivity.networkAllowed(ime)) { show("Configurar", "Cerrar"); return; }
        if (privateField() || info == null || SensitiveInputPolicy.sensitiveText(text)) {
            show("Texto protegido: no se envía", "Cerrar"); return;
        }
        if (text.isEmpty()) { show("Selecciona texto para IA", "Cerrar"); return; }
        final String apiKey = AiSettingsActivity.readKey(ime);
        if (apiKey.isEmpty()) { show("Configurar", "Cerrar"); return; }
        session.cancel();final EditorSnapshot requestSnapshot=capture();
        if(requestSnapshot==null||!requestSnapshot.hasSelection()){show("Selección no disponible","Cancelar");return;}
        final int request = generation;
        final InputConnection editor = ime.getCurrentInputConnection();
        selectionStart = ime.getAiInputConnection().getExpectedSelectionStart();
        selectionEnd = ime.getAiInputConnection().getExpectedSelectionEnd();
        selected = text; proposed = "";
        show("IA…", "Cancelar");
        final String model = AiSettingsActivity.readModel(ime);
        final String providerName=AiSettingsActivity.engine(ime);
        final String requestedTone=tone,requestedLanguage=language;
        final boolean[] complete = {false};
        session.submit(cancel -> {
            helium314.keyboard.latin.ai.provider.GeminiProvider provider = new helium314.keyboard.latin.ai.provider.GeminiProvider();
            helium314.keyboard.latin.ai.provider.GeminiProvider.Result result = provider.generate(apiKey, model,
                operation(action), requestedTone, requestedLanguage, text,
                new helium314.keyboard.latin.ai.provider.GeminiProvider.Cancellation() {
                    public boolean cancelled() { return cancel.cancelled(); }
                    public void onCancel(Runnable abort) { cancel.onCancel(abort); }
                });
            complete[0] = result.complete; return result.text;
        }, (value, error) -> {
            if (!providerName.equals(AiSettingsActivity.engine(ime)) || generation != request || ime.getCurrentInputConnection() != editor
                || privateField() || !AiSettingsActivity.networkAllowed(ime) || !requestSnapshot.matches(capture())) return;
            if (error != null) { show(providerError(error), "Cancelar"); return; }
            proposed = value == null ? "" : value;
            review.offer(requestSnapshot,proposed,complete[0]);
            if(review.result().isEmpty()){show("Resultado vacío o demasiado largo","Cancelar");return;}
            if ("Corregir".equals(action) || "Gramática".equals(action)) {
                if (!review.complete() || review.meaningRisk() || proposed.trim().isEmpty()) {
                    review.clear();
                    show("Corrección insegura o incompleta. Texto conservado", "Cerrar");
                    return;
                }
                String corrected = AutomaticCorrectionPolicy.keepSpacing(text, proposed);
                selected = "";
                proposed = "";
                review.clear();
                if (!text.equals(corrected)) finishAutomatic(requestSnapshot, corrected);
                else if (strip != null) strip.closeAiChoices();
                return;
            }
            fullReview();
        }, 35000);
    }
}
