package com.prosumerchat.app.ui.chatdetail;

import static org.junit.Assert.assertEquals;

import com.google.firebase.firestore.FirebaseFirestoreException;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

public class RecallResultPolicyTest {

    @Test
    public void classify_returnsSuccessForNull() {
        assertEquals(RecallResultPolicy.Outcome.SUCCESS, RecallResultPolicy.classify(null));
    }

    @Test
    public void classify_detectsTimeoutAndNoNetworkIncludingNestedCauses() {
        assertEquals(RecallResultPolicy.Outcome.TIMEOUT,
                RecallResultPolicy.classify(new TimeoutException("timed out")));
        assertEquals(RecallResultPolicy.Outcome.TIMEOUT,
                RecallResultPolicy.classify(new ExecutionException(new TimeoutException("nested"))));
        assertEquals(RecallResultPolicy.Outcome.NO_NETWORK,
                RecallResultPolicy.classify(new IOException("offline")));
        assertEquals(RecallResultPolicy.Outcome.NO_NETWORK,
                RecallResultPolicy.classify(new ExecutionException(new IOException("nested offline"))));
    }

    @Test
    public void classify_detectsFirestoreExceptionCodes() {
        FirebaseFirestoreException unavailable = new FirebaseFirestoreException(
                "offline", FirebaseFirestoreException.Code.UNAVAILABLE);
        FirebaseFirestoreException deadline = new FirebaseFirestoreException(
                "timeout", FirebaseFirestoreException.Code.DEADLINE_EXCEEDED);
        FirebaseFirestoreException denied = new FirebaseFirestoreException(
                "denied", FirebaseFirestoreException.Code.PERMISSION_DENIED);

        assertEquals(RecallResultPolicy.Outcome.NO_NETWORK,
                RecallResultPolicy.classify(new ExecutionException(unavailable)));
        assertEquals(RecallResultPolicy.Outcome.TIMEOUT,
                RecallResultPolicy.classify(deadline));
        assertEquals(RecallResultPolicy.Outcome.DENIED,
                RecallResultPolicy.classify(denied));
    }

    @Test
    public void classify_fallsBackToDeniedForOtherErrors() {
        assertEquals(RecallResultPolicy.Outcome.DENIED,
                RecallResultPolicy.classify(new IllegalStateException("missing")));
        assertEquals(RecallResultPolicy.Outcome.NO_NETWORK,
                RecallResultPolicy.classifyFirestoreCodeName("UNAVAILABLE"));
        assertEquals(RecallResultPolicy.Outcome.TIMEOUT,
                RecallResultPolicy.classifyFirestoreCodeName("DEADLINE_EXCEEDED"));
        assertEquals(RecallResultPolicy.Outcome.DENIED,
                RecallResultPolicy.classifyFirestoreCodeName(null));
    }
}
