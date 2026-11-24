package com.xmas.game.engine.domain;

/** A nation's vote on a UN proposal. VETO is reserved for the permanent members and ends the vote at once. */
public enum UnVoteChoice {
    YES,
    NO,
    ABSTAIN,
    VETO
}
