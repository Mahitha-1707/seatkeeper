package com.seatkeeper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.seatkeeper.support.Api;
import com.seatkeeper.support.IntegrationTestBase;

/**
 * Ordering policy and limits (see docs/BOOKING.md): transactional admission under the event-row
 * lock, all-or-nothing per request, one active hold per user per event, at most N seats per hold.
 */
class FairnessIT extends IntegrationTestBase {

    @Test
    void duplicateHoldRequestsFromOneUserGrantOnlyOneHold() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Double click", 10);
        String user = newUser("clicker");

        List<Api.Resp> results = race(6, i -> hold(user, eventId, 2));

        assertThat(results.stream().filter(r -> r.status() == 201)).hasSize(1);
        assertThat(results.stream().filter(r -> r.status() == 409
                && "ACTIVE_HOLD_EXISTS".equals(r.json().get("error").asText()))).hasSize(5);
        assertThat(dbAvailable(eventId)).isEqualTo(8);
    }

    @Test
    void holdsAreAllOrNothingAndNeverReduced() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "All or nothing", 5);
        hold(newUser("first"), eventId, 3);
        String user = newUser("wants4");

        Api.Resp r = hold(user, eventId, 4);
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.json().get("error").asText()).isEqualTo("NOT_ENOUGH_SEATS");
        assertThat(r.json().get("available").asLong()).isEqualTo(2);
        assertThat(dbCount("SELECT COUNT(*) FROM holds WHERE event_id = ? AND quantity <> 3", eventId)).isZero();
        assertThat(dbAvailable(eventId)).isEqualTo(2);
    }

    @Test
    void aLargeRequestThatDoesNotFitDoesNotBlockSmallerOnes() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Large then small", 5);
        hold(newUser("a"), eventId, 4);
        assertThat(hold(newUser("b"), eventId, 3).status()).isEqualTo(409);
        assertThat(hold(newUser("c"), eventId, 1).status()).isEqualTo(201);
        assertThat(dbAvailable(eventId)).isZero();
    }

    @Test
    void seatsPerHoldAreCappedByTheSystemLimit() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Big event", 50);
        Api.Resp r = hold(newUser("greedy"), eventId, 11);
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.json().get("maxPerHold").asInt()).isEqualTo(10);
        assertThat(hold(newUser("fine"), eventId, 10).status()).isEqualTo(201);
    }

    @Test
    void aUserCanHoldAgainAfterConfirmingOrCancelling() {
        String organiser = newOrganiser();
        long eventId = createEvent(organiser, "Again", 10);
        String user = newUser("again");
        long h1 = hold(user, eventId, 1).json().get("id").asLong();
        assertThat(hold(user, eventId, 1).status()).isEqualTo(409);
        api.post("/api/holds/" + h1 + "/cancel", user, null);
        long h2 = hold(user, eventId, 2).json().get("id").asLong();
        confirm(user, h2, "again-" + UUID.randomUUID());
        assertThat(hold(user, eventId, 1).status()).isEqualTo(201);
    }
}
