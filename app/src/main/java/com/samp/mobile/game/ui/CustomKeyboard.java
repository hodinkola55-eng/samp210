package com.samp.mobile.game.ui;

import android.app.Activity;
import android.content.Context;
import android.text.Editable;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.joom.paranoid.Obfuscate;
import com.samp.mobile.R;

import java.util.ArrayList;

@Obfuscate
public class CustomKeyboard {

    public interface InputListener {
        void OnInputEnd(String str);
    }

    private LinearLayout mInputLayout = null;
    private EditText mInputEt = null;

    private Button mButtonSlash = null;
    private Button mButtonHistoryNext = null;
    private Button mButtonHistoryPrev = null;
    private Button mButtonSend = null;
    private Button mButtonClose = null;

    private Activity mContext = null;
    private boolean mIsShowing = false;

    private String mSavedInput = null;

    private final int mMaxHistory = 20;
    private ArrayList<String> mInputHistory = null;
    private int mCurrentHistoryMessage = 0;

    private Runnable mAnimTask = null;

    public boolean IsShowing() {
        return mIsShowing;
    }

    public CustomKeyboard(Activity act) {
        mContext = act;

        ConstraintLayout layout = (ConstraintLayout) act.getLayoutInflater().inflate(R.layout.layout_keyboard, null);
        mContext.addContentView(layout, new ConstraintLayout.LayoutParams(-1, -1));

        mInputLayout = layout.findViewById(R.id.main_input);
        mInputEt = layout.findViewById(R.id.main_et_input);
        mButtonSlash = layout.findViewById(R.id.main_but_input_slash);
        mButtonHistoryPrev = layout.findViewById(R.id.main_but_input_prev);
        mButtonHistoryNext = layout.findViewById(R.id.main_but_input_next);
        mButtonSend = layout.findViewById(R.id.main_but_input_send);
        mButtonClose = layout.findViewById(R.id.main_but_input_close);

        mInputHistory = new ArrayList<>();

        mButtonSlash.setOnClickListener(view -> {
            Editable ed = mInputEt.getText();
            if (ed == null) return;
            int pos = Math.max(0, Math.min(ed.length(), mInputEt.getSelectionStart()));
            ed.insert(pos, "/");
            mInputEt.setSelection(Math.min(ed.length(), pos + 1));
        });

        mButtonHistoryPrev.setOnClickListener(view -> {
            if (mInputHistory.isEmpty()) return;
            if (mCurrentHistoryMessage < mInputHistory.size()) {
                mCurrentHistoryMessage++;
            }
            mInputEt.setText(mInputHistory.get(mCurrentHistoryMessage - 1));
            mInputEt.setSelection(mInputEt.getText().length());
        });

        mButtonHistoryNext.setOnClickListener(view -> {
            if (mCurrentHistoryMessage <= 0) return;
            mCurrentHistoryMessage--;
            if (mCurrentHistoryMessage == 0) {
                mInputEt.setText("");
                return;
            }
            mInputEt.setText(mInputHistory.get(mCurrentHistoryMessage - 1));
            mInputEt.setSelection(mInputEt.getText().length());
        });

        if (mButtonSend != null) {
            mButtonSend.setOnClickListener(view -> submitCurrentInput());
        }

        if (mButtonClose != null) {
            mButtonClose.setOnClickListener(view -> HideInputLayout());
        }

        mInputEt.setOnEditorActionListener(new EditText.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView textView, int actionId, KeyEvent keyEvent) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || actionId == EditorInfo.IME_ACTION_DONE
                        || actionId == EditorInfo.IME_ACTION_NEXT
                        || actionId == EditorInfo.IME_ACTION_GO) {
                    submitCurrentInput();
                    return true;
                }
                return false;
            }
        });

        HideInputLayout();
    }

    private void submitCurrentInput() {
        Editable editableText = mInputEt.getText();
        String str = editableText != null ? editableText.toString() : "";
        mInputEt.setText("");
        mSavedInput = "";
        OnInputEnd(str);
    }

    public void onHeightChanged(int height) {
        if (mInputLayout == null) return;
        ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) mInputLayout.getLayoutParams();
        if (params != null) {
            params.topMargin = (int) (10 * mContext.getResources().getDisplayMetrics().density);
            mInputLayout.setLayoutParams(params);
        }
    }

    public void ShowInputLayout() {
        mIsShowing = true;
        mInputLayout.setVisibility(View.INVISIBLE);

        mInputEt.requestFocus();
        InputMethodManager imm = (InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(mInputEt, InputMethodManager.SHOW_IMPLICIT);
        }

        if (mAnimTask != null) {
            mInputLayout.removeCallbacks(mAnimTask);
            mAnimTask = null;
        }

        mAnimTask = () -> {
            mInputLayout.setVisibility(View.VISIBLE);
            mInputEt.requestFocus();
            InputMethodManager imm2 = (InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm2 != null) {
                imm2.showSoftInput(mInputEt, InputMethodManager.SHOW_IMPLICIT);
            }
        };

        mInputLayout.postDelayed(mAnimTask, 60);

        mCurrentHistoryMessage = 0;

        if (mSavedInput != null) {
            mInputEt.setText(mSavedInput);
            mInputEt.setSelection(mInputEt.getText().length());
        }
    }

    public void HideInputLayout() {
        mCurrentHistoryMessage = 0;

        if (mInputEt != null && mInputEt.getEditableText() != null) {
            mSavedInput = mInputEt.getEditableText().toString();
        }

        if (mAnimTask != null) {
            mInputLayout.removeCallbacks(mAnimTask);
            mAnimTask = null;
        }

        View focus = mContext.getCurrentFocus();
        if (focus != null) {
            InputMethodManager imm = (InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
            }
        }
        if (mInputEt != null) {
            InputMethodManager imm = (InputMethodManager) mContext.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(mInputEt.getWindowToken(), 0);
            }
            mInputEt.clearFocus();
        }
        mInputLayout.setVisibility(View.GONE);

        mIsShowing = false;
    }

    private void OnInputEnd(String str) {
        if (str != null && !str.isEmpty()) {
            mInputHistory.remove(str);
            if (mInputHistory.size() >= mMaxHistory) {
                mInputHistory.remove(mInputHistory.size() - 1);
            }
            mInputHistory.add(0, str);
        }

        if (mContext instanceof InputListener) {
            ((InputListener) mContext).OnInputEnd(str != null ? str : "");
        }
    }
}
