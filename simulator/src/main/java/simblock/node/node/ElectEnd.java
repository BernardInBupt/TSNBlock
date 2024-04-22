package simblock.node.node;

import simblock.node.consensus.AbstractConsensusAlgo;
import simblock.node.routing.AbstractRoutingTable;

import static simblock.simulator.Timer.getCurrentTime;

public class ElectEnd extends End {
    /**
     * Instantiates a new Node.
     *
     * @param nodeID            the node id
     * @param numConnection     the number of connections a node can have
     * @param regionID            the region
     * @param miningPower       the mining power
     * @param routingTableName  the routing table name
     * @param consensusAlgoName the consensus algorithm name
     */
    public ElectEnd(
            int nodeID, int numConnection, int regionID, long miningPower, String routingTableName,
            String consensusAlgoName
    ) {
        super(nodeID, regionID, routingTableName, numConnection, consensusAlgoName);

        try {
            this.routingTable = (AbstractRoutingTable) Class.forName(routingTableName).getConstructor(
                    ElectEnd.class).newInstance(this);
            this.consensusAlgo = (AbstractConsensusAlgo) Class.forName(consensusAlgoName).getConstructor(
                    MiningEnd.class).newInstance(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
