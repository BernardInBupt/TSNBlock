package simblock.node.structure;

import java.util.ArrayList;
import java.util.List;

import static simblock.settings.SimulationConfiguration.ENABLE_DEBBUGER_LOG;
import static simblock.simulator.Main.DEBUGGER_TEXT_FILE;


/**
 * @author: Bernard
 * @date: 2021/7/15 11:33
 * @description:
 */
public class BlockChain {

    public List<Block> blockChain = new ArrayList<>();
    private Block parent;
    private Block forkBlock;
    private int supportNodes;
    private int forkHeight;
    private int Height;


    /**
     * Instantiates a new
     * @param announceBlock
     */
    public BlockChain(Block announceBlock) {
        this.parent = announceBlock.getParent();
        this.forkBlock = announceBlock;
        this.forkHeight = announceBlock.getHeight();
        this.supportNodes = 1;
    }
    public void ChainUpdate(Block announceBlock) {
        this.Height = announceBlock.getHeight();
        blockChain.add(announceBlock);
    }

    public void JoinChain() {
        this.supportNodes += 1;
    }
    public void DenyChain(Block validBlock) {
        this.supportNodes -= 1;
        if(supportNodes == 0){
            if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("The Chain Has Been ABANDON:" + this.parent +"Conflict In" + this.forkBlock);
            if(ENABLE_DEBBUGER_LOG)DEBUGGER_TEXT_FILE.println("forkHeight:" + this.forkHeight + "Stop At:" + this.Height +"ABANDON At:" + validBlock.getHeight());
            blockChain.clear();
        }
    }
}
