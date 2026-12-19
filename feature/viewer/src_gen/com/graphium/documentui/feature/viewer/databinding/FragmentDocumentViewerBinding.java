// Generated from res/layout/fragment_document_viewer.xml.
package com.graphium.documentui.feature.viewer.databinding;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.graphium.documentui.feature.viewer.R;

public final class FragmentDocumentViewerBinding {
    @NonNull
    private final android.widget.LinearLayout rootView;

    @NonNull
    public final com.google.android.material.appbar.AppBarLayout appBarLayout;

    @NonNull
    public final com.google.android.material.appbar.MaterialToolbar toolbar;

    @NonNull
    public final android.widget.FrameLayout viewerContentContainer;

    private FragmentDocumentViewerBinding(
            @NonNull android.widget.LinearLayout rootView,
            @NonNull com.google.android.material.appbar.AppBarLayout appBarLayout,
            @NonNull com.google.android.material.appbar.MaterialToolbar toolbar,
            @NonNull android.widget.FrameLayout viewerContentContainer) {
        this.rootView = rootView;
        this.appBarLayout = appBarLayout;
        this.toolbar = toolbar;
        this.viewerContentContainer = viewerContentContainer;
    }

    @NonNull
    public android.widget.LinearLayout getRoot() {
        return rootView;
    }

    @NonNull
    public static FragmentDocumentViewerBinding inflate(@NonNull LayoutInflater inflater) {
        return inflate(inflater, null, false);
    }

    @NonNull
    public static FragmentDocumentViewerBinding inflate(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.fragment_document_viewer, parent, false);
        if (attachToParent) {
            parent.addView(root);
        }
        return bind(root);
    }

    @NonNull
    public static FragmentDocumentViewerBinding bind(@NonNull View rootView) {
        com.google.android.material.appbar.AppBarLayout appBarLayout = rootView.findViewById(R.id.appBarLayout);
        if (appBarLayout == null) {
            throw new NullPointerException("Missing required view with ID: "
                    + rootView.getResources().getResourceName(R.id.appBarLayout));
        }
        com.google.android.material.appbar.MaterialToolbar toolbar = rootView.findViewById(R.id.toolbar);
        if (toolbar == null) {
            throw new NullPointerException("Missing required view with ID: "
                    + rootView.getResources().getResourceName(R.id.toolbar));
        }
        android.widget.FrameLayout viewerContentContainer = rootView.findViewById(R.id.viewerContentContainer);
        if (viewerContentContainer == null) {
            throw new NullPointerException("Missing required view with ID: "
                    + rootView.getResources().getResourceName(R.id.viewerContentContainer));
        }
        return new FragmentDocumentViewerBinding((android.widget.LinearLayout) rootView, appBarLayout, toolbar, viewerContentContainer);
    }
}
