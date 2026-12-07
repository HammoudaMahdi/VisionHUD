package com.hammouda.visionhud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Provider-independent boundary. Implementations run off the UI thread. */
interface AiProvider {
    enum Action { SEARCH_DESTINATION, CLARIFY, CANCEL, ANSWER }

    final class Turn {
        final String role, text;
        Turn(String role, String text) {
            this.role = role; this.text = text;
        }
    }

    final class Request {
        final String transcript;
        final List<Turn> history;
        final boolean knowledgeAllowed;
        Request(String transcript, List<Turn> history) {
            this(transcript, history, false);
        }
        Request(String transcript, List<Turn> history, boolean knowledgeAllowed) {
            this.transcript = transcript;
            this.knowledgeAllowed = knowledgeAllowed;
            this.history = Collections.unmodifiableList(new ArrayList<>(history));
        }
    }

    final class Reply {
        final Action action;
        final String query, message;
        Reply(Action action, String query, String message) {
            if (action == null || query == null || message == null
                    || message.length() > 500 || query.length() > 250
                    || (action == Action.SEARCH_DESTINATION && query.trim().length() < 3)
                    || (action != Action.SEARCH_DESTINATION && !query.isEmpty()))
                throw new IllegalArgumentException("Invalid assistant reply");
            this.action = action; this.query = query.trim(); this.message = message.trim();
        }
    }

    Reply respond(Request request) throws Exception;
}
