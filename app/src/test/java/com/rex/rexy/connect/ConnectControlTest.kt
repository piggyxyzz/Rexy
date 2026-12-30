package com.rex.rexy.connect

import java.net.Socket
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectControlTest {
    @Test fun closingTheTransportEndsAuthorizationBeforeWorkerCleanup() {
        val session = checkNotNull(ConnectControl.start(Socket()))
        try {
            assertFalse(ConnectControl.isAuthorized(session))
            session.authorize()
            assertTrue(ConnectControl.isAuthorized(session))
            session.socket.close()
            assertFalse(ConnectControl.isAuthorized(session))
        } finally {
            ConnectControl.end(session)
        }
    }

    @Test fun replacedSessionCannotRevokeItsSuccessor() {
        val previous = checkNotNull(ConnectControl.start(Socket()))
        previous.authorize()
        val current = checkNotNull(ConnectControl.start(Socket()))
        try {
            assertTrue(previous.socket.isClosed)
            assertFalse(ConnectControl.isAuthorized(previous))
            assertFalse(ConnectControl.isAuthorized(current))
            current.authorize()
            ConnectControl.revoke(acknowledge = previous)
            assertTrue(ConnectControl.isAuthorized(current))
        } finally {
            ConnectControl.end(current)
        }
    }
}
