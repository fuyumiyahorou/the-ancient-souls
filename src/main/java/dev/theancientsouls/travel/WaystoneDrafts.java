package dev.theancientsouls.travel;

import java.util.HashMap;
import java.util.Map;

/** One menu, one dimension. A pin can move a different destination into the same slot. */
final class WaystoneDrafts {
    private final Map<Long,String> edits = new HashMap<>();

    void input(long position, String value) {
        if (Travel.validName(value)) edits.put(position,value);
    }

    String display(long position, String serverName) {
        String draft = edits.get(position);
        // Only the matching server echo clears a draft. Later typing survives a delayed save.
        if (draft != null && !draft.strip().equals(serverName)) return draft;
        edits.remove(position);
        return serverName;
    }

    void clear() { edits.clear(); }
}
