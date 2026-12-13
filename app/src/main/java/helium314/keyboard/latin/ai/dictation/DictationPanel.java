// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.dictation;

import android.content.Context;
import android.widget.*;
import helium314.keyboard.keyboard.gifs.InternalInputPanel;
import helium314.keyboard.latin.ai.panels.PanelViews;

/** One surface for listening, processing and recoverable errors; never a provisional editor. */
public final class DictationPanel extends LinearLayout implements InternalInputPanel {
    public interface Actions {void finish();void cancel();void literal();void edit();void retry();void settings();}
    private final Chronometer elapsed;
    private final Actions actions;private final TextView state;private final Button finish,edit,retry;private boolean closed;
    public DictationPanel(Context context,Actions actions){
        super(context);this.actions=actions;PanelViews.style(this);
        LinearLayout header=PanelViews.row(context);PanelViews.button(header,"ABC",actions::cancel);header.addView(PanelViews.label(context,"Dictado inteligente"),new LayoutParams(0,-2,2));PanelViews.button(header,"Ajustes",actions::settings);addView(header);
        ScrollView scroll=new ScrollView(context);LinearLayout content=new LinearLayout(context);content.setOrientation(VERTICAL);content.setPadding(12,12,12,12);scroll.addView(content);addView(scroll,new LayoutParams(-1,0,1));
        state=PanelViews.label(context,"Preparando micrófono…");state.setTextSize(17);
        state.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(state);
        elapsed = new Chronometer(context);
        elapsed.setTextColor(state.getCurrentTextColor());
        elapsed.setGravity(android.view.Gravity.CENTER);
        elapsed.setTextSize(20);
        elapsed.setVisibility(GONE);
        content.addView(elapsed);
        content.addView(PanelViews.label(context,"El dictado literal usa el motor del dispositivo."));
        LinearLayout modes=PanelViews.row(context);edit=PanelViews.button(modes,"Editar texto",actions::edit);PanelViews.button(modes,"Dictado literal",actions::literal);addView(modes);
        LinearLayout footer=PanelViews.row(context);finish=PanelViews.button(footer,"Terminar",actions::finish);retry=PanelViews.button(footer,"Volver a dictar",actions::retry);retry.setVisibility(GONE);PanelViews.button(footer,"Cancelar",actions::cancel);// Keep stop/cancel directly below the header, clear of gesture navigation.
        addView(footer, 1);
        finish.setEnabled(false);
        setPadding(getPaddingLeft(), getPaddingTop(), getPaddingRight(), PanelViews.dp(context, 54));
    }
    public void listening(boolean editing){
        elapsed.setBase(android.os.SystemClock.elapsedRealtime());
        elapsed.setVisibility(VISIBLE);
        elapsed.start();
        state.setText(editing?"Di el cambio que quieres hacer en el texto seleccionado o en tu borrador.":"Escuchando… Habla con naturalidad; termina cuando estés listo.");finish.setEnabled(true);edit.setEnabled(!editing);retry.setVisibility(GONE);}
    public void processing(){elapsed.stop();state.setText("Procesando el audio…");finish.setEnabled(false);edit.setEnabled(false);retry.setVisibility(GONE);}
    public void error(String value){elapsed.stop();elapsed.setVisibility(GONE);state.setText(value+" La escritura normal sigue disponible.");finish.setEnabled(false);edit.setEnabled(true);retry.setVisibility(VISIBLE);}
    @Override public void onCodeInput(int code){}
    @Override public void onTextInput(String text){}
    @Override public void close(){if(closed)return;closed=true;elapsed.stop();actions.cancel();}
}
