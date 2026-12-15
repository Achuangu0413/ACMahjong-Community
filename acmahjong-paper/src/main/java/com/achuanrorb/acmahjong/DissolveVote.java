package com.achuanrorb.acmahjong;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** A fixed electorate. Disconnects never cast votes. Only the table can apply the result. */
final class DissolveVote {
    enum Result { INVALID, PENDING, DECLINED, APPROVED }
    final String token=UUID.randomUUID().toString();
    final Set<UUID> voters;
    final String initiator;
    private final Set<UUID> yes=new HashSet<>();
    private int remaining=30*20;

    DissolveVote(Set<UUID> voters) { this(voters,"玩家"); }
    DissolveVote(Set<UUID> voters,String initiator) {
        this.initiator=initiator;
        if (voters.isEmpty()) throw new IllegalArgumentException("no participants");
        this.voters=Set.copyOf(voters);
    }

    boolean tick() { return --remaining<=0; }
    int seconds() { return (remaining+19)/20; }
    int count() { return yes.size(); }
    boolean pending(UUID id) { return voters.contains(id) && !yes.contains(id); }

    Result cast(UUID id,String event,boolean approve) {
        if (remaining<=0 || !token.equals(event) || !pending(id)) return Result.INVALID;
        if (approve && yes.add(id) && count()<voters.size()) return Result.PENDING;
        remaining=0;
        return approve ? Result.APPROVED : Result.DECLINED;
    }
}
