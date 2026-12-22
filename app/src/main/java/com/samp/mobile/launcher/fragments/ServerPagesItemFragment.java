package com.samp.mobile.launcher.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.samp.mobile.R;
import com.samp.mobile.launcher.MainActivity;
import com.samp.mobile.launcher.adapters.FavouriteServerAdapter;
import com.samp.mobile.launcher.adapters.ServerAdapter;

public class ServerPagesItemFragment extends Fragment {

    private int pagePosition;

    public static ServerPagesItemFragment newInstance(int page) {
        ServerPagesItemFragment instance = new ServerPagesItemFragment();
        Bundle bundle = new Bundle();
        bundle.putInt("page", page);
        instance.setArguments(bundle);
        return instance;
    }

    public int getPage() {
        return pagePosition;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            pagePosition = getArguments().getInt("page", 0);
        }
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        MainActivity.hideKeyboard(getActivity());
        View view;

        if (pagePosition == 0) {
            view = inflater.inflate(R.layout.fragment_internet, container, false);
            RecyclerView rv = view.findViewById(R.id.server_recycler);
            if (rv.getItemAnimator() instanceof SimpleItemAnimator) {
                ((SimpleItemAnimator) rv.getItemAnimator()).setSupportsChangeAnimations(false);
            }
            rv.setLayoutManager(new LinearLayoutManager(view.getContext()));
            ServerAdapter adapter = new ServerAdapter(requireActivity(), pagePosition);
            rv.setAdapter(adapter);

            view.findViewById(R.id.buttonCustomServer).setOnClickListener(v -> {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).getServersInfo();
                    Toast.makeText(getContext(), "Обновление списка серверов...", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            view = inflater.inflate(R.layout.fragment_favorite, container, false);
            RecyclerView rv = view.findViewById(R.id.server_recycler);
            if (rv.getItemAnimator() instanceof SimpleItemAnimator) {
                ((SimpleItemAnimator) rv.getItemAnimator()).setSupportsChangeAnimations(false);
            }
            rv.setLayoutManager(new LinearLayoutManager(view.getContext()));
            FavouriteServerAdapter adapter = new FavouriteServerAdapter(requireActivity());
            rv.setAdapter(adapter);

            view.findViewById(R.id.buttonServer).setOnClickListener(v -> {
                ServerAddFragment dialog = new ServerAddFragment(requireActivity(), adapter);
                dialog.show();
            });
        }

        return view;
    }
}
