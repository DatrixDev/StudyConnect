package com.studyconnect.client.view;

import com.studyconnect.common.ui.StateView;

import java.awt.Component;
import java.awt.Container;


public final class StateViews {
    private StateViews() {
    }


    public static StateView shown(Container root) {
        for (Component child : root.getComponents()) {
            if (!child.isVisible()) continue;
            if (child instanceof StateView state) return state;
            if (child instanceof Container container) {
                StateView found = shown(container);
                if (found != null) return found;
            }
        }
        return null;
    }
}
