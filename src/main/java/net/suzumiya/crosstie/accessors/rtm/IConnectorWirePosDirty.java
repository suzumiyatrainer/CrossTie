package net.suzumiya.crosstie.accessors.rtm;

/** Marks the cached connector wire endpoint for recalculation on next access. */
public interface IConnectorWirePosDirty {

    void crosstie$markWirePosDirty();
}
