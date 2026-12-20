package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;

import com.prosumerchat.app.outbox.OutboxUploadDecision;

import org.junit.Test;

public class OutboxUploadDecisionTest {

    @Test
    public void mediaWithoutMediaIdOrUrl_performsUploadThenSend() {
        OutboxUploadDecision.Action action = OutboxUploadDecision.decideNextAction(
                "UPLOAD", null, null, 0, true
        );
        assertEquals(OutboxUploadDecision.Action.PERFORM_UPLOAD_THEN_SEND, action);
    }

    @Test
    public void mediaAlreadyUploadedOnStage1_skipsReuploadAndOnlySends() {
        OutboxUploadDecision.Action action = OutboxUploadDecision.decideNextAction(
                "UPLOAD",
                "abc123sha256",
                "https://res.cloudinary.com/demo/image/upload/v1/sample.webp",
                1,
                true
        );
        assertEquals(OutboxUploadDecision.Action.SKIP_TO_SEND, action);
    }

    @Test
    public void maxRetriesReached_marksPermanentFailure() {
        OutboxUploadDecision.Action action = OutboxUploadDecision.decideNextAction(
                "UPLOAD", null, null, OutboxUploadDecision.MAX_RETRIES, true
        );
        assertEquals(OutboxUploadDecision.Action.MARK_PERMANENT_FAILURE, action);
    }

    @Test
    public void backoffDelay_increasesExponentially() {
        assertEquals(2000L, OutboxUploadDecision.computeBackoffDelayMs(0));
        assertEquals(4000L, OutboxUploadDecision.computeBackoffDelayMs(1));
        assertEquals(8000L, OutboxUploadDecision.computeBackoffDelayMs(2));
    }
}
