// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.ai.panels;

import android.content.Context;
import android.widget.*;
import helium314.keyboard.keyboard.gifs.InternalInputPanel;

/** Explicit actions only. Opening this sheet never initiates a model request. */
public final class WritingToolsPanel extends LinearLayout implements InternalInputPanel {
    public interface Host { void choose(String action); }
    private Host host;

    public WritingToolsPanel(Context context, boolean selection, boolean connected, boolean restricted, Host host) {
        super(context);
        this.host = host;
        PanelViews.style(this);
        LinearLayout header = PanelViews.row(context);
        TextView title = PanelViews.label(context, "Asistente de escritura");
        title.setTextSize(18);
        header.addView(title, new LayoutParams(0, -2, 3));
        PanelViews.button(header, "ABC", () -> choose("Cerrar")).setContentDescription("Volver al teclado");
        addView(header);
        ScrollView scroll = new ScrollView(context);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        scroll.addView(body);
        addView(scroll, new LayoutParams(-1, 0, 1));
        if (restricted) {
            body.addView(PanelViews.label(context, "La asistencia está desactivada en este campo para proteger tu información."));
            row(body, "Volver al teclado", "Cerrar");
            return;
        }
        body.addView(PanelViews.label(context, selection
                ? "La IA recibe la selección. Corregir y Gramática se aplican al instante. Retroceso deshace el cambio."
                : "Selecciona texto en la app para usar estas acciones con IA."));
        if (!connected) {
            body.addView(PanelViews.label(context, "Configura tu clave y permite las acciones manuales en Ajustes de IA."));
        }
        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(VERTICAL);
        row(actions, "Corregir", "Corregir", "Gramática", "Gramática", "Claridad", "Claridad");
        row(actions, "Reescribir", "Reescribir", "Acortar", "Acortar", "Ampliar", "Expandir");
        row(actions, "Resumir", "Resumir", "Traducir", "Traducir", "Responder", "Respuesta");
        for (int i = 0; i < actions.getChildCount(); i++) {
            LinearLayout line = (LinearLayout) actions.getChildAt(i);
            for (int j = 0; j < line.getChildCount(); j++)
                line.getChildAt(j).setEnabled(selection && connected);
        }
        body.addView(actions);
        row(body, "Ajustes de IA", "Configurar");
        body.addView(PanelViews.label(context, "Herramientas del teclado"));
        row(body, "Dictado", "Dictado", "A mano", "Escritura a mano");
        row(body, "Traducir en vivo", "Traducir en vivo", "GIF y stickers", "GIF");
        body.addView(PanelViews.label(context, "Mantén pulsado ✨ en la barra del teclado para abrir el portapapeles."));
    }
    private void row(LinearLayout body, String... items) {
        LinearLayout row = PanelViews.row(getContext());
        int columns = getResources().getConfiguration().fontScale >= 1.3f ? 2 : 3;
        if (getResources().getConfiguration().fontScale >= 1.8f) columns = 1;
        for (int i = 0; i < items.length; i += 2) {
            if (i > 0 && (i / 2) % columns == 0) {
                body.addView(row);
                row = PanelViews.row(getContext());
            }
            String action = items[i+1];
            PanelViews.button(row, items[i], () -> choose(action));
        }
        body.addView(row);
    }
    private void choose(String action) {
        Host current = host;
        host = null;
        if (current != null) current.choose(action);
    }
    @Override public void close() { host = null; }
    @Override public void onTextInput(String text) {}
    @Override public void onCodeInput(int code) {}
}
