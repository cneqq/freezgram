package org.telegram.ui;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.Components.LayoutHelper;

public class ChatActivityContainer extends FrameLayout {

    public final ChatActivity chatActivity;
    private final INavigationLayout parentLayout;
    private View fragmentView;
    private boolean created;
    private boolean destroyed;
    private boolean resumed;

    public ChatActivityContainer(
        Context context,
        INavigationLayout parentLayout,
        Bundle args
    ) {
        super(context);
        this.parentLayout = parentLayout;

        chatActivity = new ChatActivity(args) {
            @Override
            public void setNavigationBarColor(int color) {}

            @Override
            protected void onSearchLoadingUpdate(boolean loading) {
                ChatActivityContainer.this.onSearchLoadingUpdate(loading);
            }
        };
        chatActivity.isInsideContainer = true;
    }

    private int topPadding;
    public void setTopPadding(int topPadding) {
        this.topPadding = topPadding;
    }

    protected void onSearchLoadingUpdate(boolean loading) {

    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        initChatActivity();
    }

    protected void initChatActivity() {
        // Detaching a cached tab is temporary. Its owner explicitly ends the fragment lifetime.
        if (destroyed || created || !chatActivity.onFragmentCreate()) {
            return;
        }
        created = true;

        fragmentView = chatActivity.fragmentView;
        chatActivity.setParentLayout(parentLayout);
        if (fragmentView == null) {
            fragmentView = chatActivity.createView(getContext());
        } else {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                chatActivity.onRemoveFromParent();
                parent.removeView(fragmentView);
            }
        }
        if (chatActivity.getChatListView() != null && topPadding != 0) {
            chatActivity.getChatListView().setPadding(0, topPadding, 0, 0);
        }
        chatActivity.openedInstantly();
        addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        if (isActive) {
            onResume();
        }
        onChatCreated();
    }

    protected void onChatCreated() {}

    private boolean isActive = true;
    public void onPause() {
        isActive = false;
        if (resumed) {
            resumed = false;
            chatActivity.onPause();
        }
    }

    public void onResume() {
        isActive = true;
        if (!destroyed && !resumed && fragmentView != null) {
            resumed = true;
            chatActivity.onResume();
        }
    }

    /** Permanent disposal by the owning fragment or page cache; safe before first attach. */
    public final void destroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        if (created) {
            onPause();
            chatActivity.onFragmentDestroy();
        }
    }
}
