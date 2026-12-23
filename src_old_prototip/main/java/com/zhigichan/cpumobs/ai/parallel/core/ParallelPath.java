package com.zhigichan.cpumobs.parallel.core;

import com.zhigichan.cpumobs.engine.EntityChairData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.List;

public class ParallelPath {
    private final List<ParallelPathfinder.PathNode> nodes;
    private int nextNodeIndex;
    private final BlockPos target;
    private final float distToTarget;
    private final boolean reached;

    public ParallelPath(List<ParallelPathfinder.PathNode> nodes, BlockPos target, boolean reached) {
        this.nodes = nodes;
        this.target = target;
        if (nodes.isEmpty()) {
            this.distToTarget = Float.MAX_VALUE;
        } else {
            ParallelPathfinder.PathNode last = nodes.get(nodes.size() - 1);
            this.distToTarget = Math.abs(last.x - target.getX())
                    + Math.abs(last.y - target.getY())
                    + Math.abs(last.z - target.getZ());
        }
        this.reached = reached;
    }

    public void advance() {
        this.nextNodeIndex++;
    }

    public boolean notStarted() {
        return this.nextNodeIndex <= 0;
    }

    public boolean isDone() {
        return this.nextNodeIndex >= this.nodes.size();
    }

    @Nullable
    public ParallelPathfinder.PathNode getEndNode() {
        return !this.nodes.isEmpty() ? this.nodes.get(this.nodes.size() - 1) : null;
    }

    public ParallelPathfinder.PathNode getNode(int index) {
        return this.nodes.get(index);
    }

    public int getNodeCount() {
        return this.nodes.size();
    }

    public int getNextNodeIndex() {
        return this.nextNodeIndex;
    }

    public void setNextNodeIndex(int index) {
        this.nextNodeIndex = index;
    }

    public Vec3 getEntityPosAtNode(EntityChairData chair, int index) {
        ParallelPathfinder.PathNode node = this.nodes.get(index);
        double bbWidth = chair.boundingBox.getXsize();
        double offset = ((int) (bbWidth + 1.0)) * 0.5;
        return new Vec3(node.x + offset, node.y, node.z + offset);
    }

    public Vec3 getNextEntityPos(EntityChairData chair) {
        return this.getEntityPosAtNode(chair, this.nextNodeIndex);
    }

    public ParallelPathfinder.PathNode getNextNode() {
        return this.nodes.get(this.nextNodeIndex);
    }

    public boolean sameAs(@Nullable ParallelPath other) {
        if (other == null) {
            return false;
        }
        if (other.nodes.size() != this.nodes.size()) {
            return false;
        }
        for (int i = 0; i < this.nodes.size(); i++) {
            ParallelPathfinder.PathNode n1 = this.nodes.get(i);
            ParallelPathfinder.PathNode n2 = other.nodes.get(i);
            if (n1.x != n2.x || n1.y != n2.y || n1.z != n2.z) {
                return false;
            }
        }
        return true;
    }

    public boolean canReach() {
        return this.reached;
    }

    public BlockPos getTarget() {
        return this.target;
    }

    public float getDistToTarget() {
        return this.distToTarget;
    }
}
