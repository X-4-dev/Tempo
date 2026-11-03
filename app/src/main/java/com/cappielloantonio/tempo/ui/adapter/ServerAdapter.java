package com.cappielloantonio.tempo.ui.adapter;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.cappielloantonio.tempo.databinding.ItemLoginServerBinding;
import com.cappielloantonio.tempo.interfaces.ClickCallback;
import com.cappielloantonio.tempo.model.Server;

/** The saved servers on the login page. */
public class ServerAdapter extends BindingListAdapter<Server, ItemLoginServerBinding> {
    private final ClickCallback click;

    public ServerAdapter(ClickCallback click) {
        this.click = click;
    }

    @NonNull
    @Override
    protected ItemLoginServerBinding inflate(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent) {
        return ItemLoginServerBinding.inflate(inflater, parent, false);
    }

    @Override
    protected void onCreated(@NonNull Holder<ItemLoginServerBinding> holder) {
        holder.item.serverNameTextView.setSelected(true);
        onTap(holder, holder.itemView, server -> click.onServerClick(bundle(server)));
        onLongPress(holder, holder.itemView, server -> {
            click.onServerLongClick(bundle(server));
            return true;
        });
    }

    @Override
    protected void bind(@NonNull Holder<ItemLoginServerBinding> holder, @NonNull Server server) {
        holder.item.serverNameTextView.setText(server.getServerName());
        holder.item.serverAddressTextView.setText(server.getAddress());
    }

    @Override
    protected Object idOf(@NonNull Server server) {
        return server.getServerId();
    }

    // A data class: an edited server (renamed, a new address) is drawn again
    @Override
    protected boolean sameContents(@NonNull Server before, @NonNull Server after) {
        return before.equals(after);
    }

    private static Bundle bundle(Server server) {
        Bundle bundle = new Bundle();
        bundle.putParcelable("server_object", server);
        return bundle;
    }
}
