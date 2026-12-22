package com.samp.mobile.launcher.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.adapters.ServerAdapter;

public class ServersFragment extends Fragment {

    private ServerAdapter mAdapter;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_servers, container, false);
        MainActivity.hideKeyboard(getActivity());

        RecyclerView rv = view.findViewById(R.id.server_recycler);
        if (rv.getItemAnimator() instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) rv.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        rv.setLayoutManager(new LinearLayoutManager(view.getContext()));
        mAdapter = new ServerAdapter(requireActivity(), 0);
        rv.setAdapter(mAdapter);

        view.findViewById(R.id.btn_refresh_servers).setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).getServersInfo();
                Toast.makeText(getContext(), "Обновление онлайна...", Toast.LENGTH_SHORT).show();
            }
        });

        return view;
    }

    public void refreshList() {
        if (mAdapter != null) {
            mAdapter.notifyDataSetChanged();
        }
    }
}
