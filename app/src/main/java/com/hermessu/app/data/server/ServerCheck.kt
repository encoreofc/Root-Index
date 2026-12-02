package com.hermessu.app.data.server

import com.hermessu.app.data.device.DeviceIdentity

/**
 * "Does the server already have files for this phone?" One public request, no sign-in, nothing uploaded.
 *
 * [run] takes the way to fetch a path as a function, so the real [ApiClient] and a test double fit the
 * same slot. Blocking when the fetch is; call from a background thread.
 */
object ServerCheck {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class Done(val identity: DeviceIdentity, val match: MatchResult) : State
        data class Failed(val message: String) : State
    }

    fun run(identity: DeviceIdentity, get: (String) -> ApiClient.Reply): State {
        if (!identity.usable) {
            return State.Failed("This phone's build details could not be read: no fingerprint or model.")
        }
        return when (val reply = get(ServerProtocol.matchPath(identity))) {
            is ApiClient.Reply.Ok -> {
                val match = MatchResult.parse(reply.body)
                if (match == null) State.Failed("The server's reply was not understood.") else State.Done(identity, match)
            }
            is ApiClient.Reply.Error -> State.Failed(
                if (reply.code == "rate_limited") "The server says too many requests. Try again in a while."
                else "The server returned an error: ${reply.code}."
            )
            is ApiClient.Reply.Offline -> State.Failed("Could not reach the server: ${reply.reason}")
        }
    }
}
