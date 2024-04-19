package simblock.node.structure;

import simblock.node.Node;

import static simblock.settings.SimulationConfiguration.ALGO;
import static simblock.settings.SimulationConfiguration.TABLE;
import static simblock.simulator.Main.genMiningPower;

public class Main {

    public static void main(String[] args) {
        Node from = new Node(1, 1, 1, genMiningPower(), TABLE,
                ALGO, false, false, false);
        Node to = new Node(2, 1, 1, genMiningPower(), TABLE,
                ALGO, false, false, false);


        transaction A = new transaction(from, to, 0.01F,0.1F);
        System.out.println("hashCode" + A.hashCode());
        System.out.println("toString" + A.toString());
        System.out.println("getClass" + A.getClass());
    }
}