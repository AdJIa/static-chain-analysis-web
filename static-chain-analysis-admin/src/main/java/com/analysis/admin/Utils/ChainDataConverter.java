package com.analysis.admin.Utils;

import com.analysis.admin.Pojo.Entities.AnalysisChainEdge;
import com.analysis.admin.Pojo.Entities.AnalysisChainLink;
import com.analysis.admin.Pojo.Entities.AnalysisChainNodeEntity;
import com.analysis.core.Entitys.Chain.ChainNode;
import com.analysis.core.Entitys.DTO.RecordDTO;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

import static com.analysis.tools.Config.Code.METHOD_SPLIT;

/**
 * 将 ChainNode 树结构转换为可存储的链路数据
 */
@Slf4j
public class ChainDataConverter {
    
    /**
     * 节点类型常量
     */
    public static final int NODE_TYPE_MIDDLE = 0;      // 中间节点
    public static final int NODE_TYPE_CHANGED = 1;     // 改动的接口
    public static final int NODE_TYPE_AFFECTED = 2;    // 受影响的接口
    
    /**
     * 将调用链转换为链路数据
     * @param changedMethod 改动的接口（类名#方法名）
     * @param chainNode 调用链的根节点
     * @param entrance 入口信息
     * @param entranceClassName 入口的类名
     * @param entranceMethodName 入口的方法名
     * @param taskId 任务ID
     * @return 链路数据列表（一个改动接口可能对应多个受影响接口）
     */
    public static List<ChainLinkData> convertToChainData(
            String changedMethod, 
            ChainNode chainNode, 
            RecordDTO.Entrance entrance, 
            String entranceClassName,
            String entranceMethodName,
            Integer taskId) {
        
        List<ChainLinkData> chainLinkDataList = new ArrayList<>();
        
        if (entrance == null || entrance.getValue() == null || entrance.getValue().isEmpty()) {
            log.warn("入口信息为空，跳过转换: {}", changedMethod);
            return chainLinkDataList;
        }
        
        // 构建入口的完整方法名
        String affectedApiMethod = entranceClassName + METHOD_SPLIT + entranceMethodName;
        
        // 为每个API URI创建一条链路（HTTP可能有多个URL，Dubbo/Kafka/GRPC通常只有一个）
        for (String apiUri : entrance.getValue()) {
            ChainLinkData linkData = new ChainLinkData();
            
            // 创建链路记录
            AnalysisChainLink link = new AnalysisChainLink();
            link.setTaskId(taskId);
            link.setChangedMethod(changedMethod);
            link.setAffectedApi(affectedApiMethod);
            link.setApiType(entrance.getType());
            link.setApiUri(apiUri);
            linkData.setLink(link);
            
            // 提取完整的调用路径
            List<PathNode> path = extractPath(chainNode, changedMethod, affectedApiMethod);
            linkData.setPath(path);
            
            chainLinkDataList.add(linkData);
        }
        
        return chainLinkDataList;
    }
    
    /**
     * 提取从改动接口到受影响接口的完整路径
     * 注意：ChainNode 是从改动节点向上构建的（通过prevs），
     * 所以我们需要找到入口节点，然后通过nexts向下遍历回改动节点
     */
    private static List<PathNode> extractPath(ChainNode chainNode, String changedMethod, String affectedApi) {
        List<PathNode> path = new ArrayList<>();
        
        // 找到入口节点（affectedApi对应的节点）
        ChainNode entranceNode = findNodeByKey(chainNode, affectedApi);
        if (entranceNode == null) {
            // 如果找不到入口节点，从改动节点开始向上构建路径
            extractPathUpward(chainNode, changedMethod, affectedApi, path, new HashSet<>(), 0);
            // 反转路径，使其从入口到改动接口
            Collections.reverse(path);
            return path;
        }
        
        // 从入口节点通过nexts向下遍历到改动节点
        extractPathDownward(entranceNode, changedMethod, path, new HashSet<>(), 0);
        
        return path;
    }
    
    /**
     * 从入口节点向下遍历到改动节点（通过nexts）
     */
    private static void extractPathDownward(
            ChainNode node,
            String changedMethod,
            List<PathNode> path,
            Set<String> visited,
            int sequence) {
        
        if (node == null) {
            return;
        }
        
        String nodeKey = node.getCurrentClassName() + METHOD_SPLIT + node.getCurrentMethodName();
        
        // 防止循环
        if (visited.contains(nodeKey)) {
            return;
        }
        visited.add(nodeKey);
        
        // 确定节点类型
        int nodeType = NODE_TYPE_MIDDLE;
        if (nodeKey.equals(changedMethod)) {
            nodeType = NODE_TYPE_CHANGED;
        } else {
            // 检查是否是入口节点（序列号为0且不是改动节点）
            nodeType = (sequence == 0 && !nodeKey.equals(changedMethod)) ? NODE_TYPE_AFFECTED : NODE_TYPE_MIDDLE;
        }
        
        // 创建路径节点
        PathNode pathNode = new PathNode();
        pathNode.setClassName(node.getCurrentClassName());
        pathNode.setMethodName(node.getCurrentMethodName());
        pathNode.setNodeType(nodeType);
        pathNode.setSequence(sequence);
        pathNode.setNodeKey(nodeKey);
        path.add(pathNode);
        
        // 如果已经到达改动节点，停止遍历
        if (nodeKey.equals(changedMethod)) {
            return;
        }
        
        // 继续向下遍历（nexts 是被当前方法调用的方法）
        if (node.getNexts() != null && !node.getNexts().isEmpty()) {
            for (ChainNode nextNode : node.getNexts().values()) {
                extractPathDownward(nextNode, changedMethod, path, visited, sequence + 1);
                // 只取第一个找到的路径
                if (path.stream().anyMatch(p -> p.getNodeKey().equals(changedMethod))) {
                    break;
                }
            }
        }
    }
    
    /**
     * 从改动节点向上遍历（通过prevs，作为备选方案）
     */
    private static void extractPathUpward(
            ChainNode node,
            String changedMethod,
            String affectedApi,
            List<PathNode> path,
            Set<String> visited,
            int sequence) {
        
        if (node == null) {
            return;
        }
        
        String nodeKey = node.getCurrentClassName() + METHOD_SPLIT + node.getCurrentMethodName();
        
        // 防止循环
        if (visited.contains(nodeKey)) {
            return;
        }
        visited.add(nodeKey);
        
        // 确定节点类型
        int nodeType = NODE_TYPE_MIDDLE;
        if (nodeKey.equals(changedMethod)) {
            nodeType = NODE_TYPE_CHANGED;
        } else if (nodeKey.equals(affectedApi) || affectedApi.startsWith(nodeKey)) {
            nodeType = NODE_TYPE_AFFECTED;
        }
        
        // 创建路径节点
        PathNode pathNode = new PathNode();
        pathNode.setClassName(node.getCurrentClassName());
        pathNode.setMethodName(node.getCurrentMethodName());
        pathNode.setNodeType(nodeType);
        pathNode.setSequence(sequence);
        pathNode.setNodeKey(nodeKey);
        path.add(pathNode);
        
        // 继续向上遍历（prev 是调用当前方法的方法）
        if (node.getPrevs() != null && !node.getPrevs().isEmpty()) {
            for (ChainNode prevNode : node.getPrevs().values()) {
                extractPathUpward(prevNode, changedMethod, affectedApi, path, visited, sequence + 1);
            }
        }
    }
    
    /**
     * 在树中查找指定key的节点
     */
    private static ChainNode findNodeByKey(ChainNode root, String targetKey) {
        if (root == null) {
            return null;
        }
        
        String nodeKey = root.getCurrentClassName() + METHOD_SPLIT + root.getCurrentMethodName();
        if (nodeKey.equals(targetKey) || targetKey.startsWith(nodeKey)) {
            return root;
        }
        
        // 在prevs中查找
        if (root.getPrevs() != null) {
            for (ChainNode prevNode : root.getPrevs().values()) {
                ChainNode found = findNodeByKey(prevNode, targetKey);
                if (found != null) {
                    return found;
                }
            }
        }
        
        // 在nexts中查找
        if (root.getNexts() != null) {
            for (ChainNode nextNode : root.getNexts().values()) {
                ChainNode found = findNodeByKey(nextNode, targetKey);
                if (found != null) {
                    return found;
                }
            }
        }
        
        return null;
    }
    
    /**
     * 将 ChainLinkData 转换为数据库实体列表
     */
    public static class ChainLinkData {
        private AnalysisChainLink link;
        private List<PathNode> path;
        
        /**
         * 转换为节点实体列表
         */
        public List<AnalysisChainNodeEntity> toNodeEntities(Integer linkId) {
            List<AnalysisChainNodeEntity> nodes = new ArrayList<>();
            Map<String, Integer> nodeIdMap = new HashMap<>();
            
            // 先按顺序创建所有节点
            for (PathNode pathNode : path) {
                AnalysisChainNodeEntity nodeEntity = new AnalysisChainNodeEntity();
                nodeEntity.setLinkId(linkId);
                nodeEntity.setClassName(pathNode.getClassName());
                nodeEntity.setMethodName(pathNode.getMethodName());
                nodeEntity.setNodeType(pathNode.getNodeType());
                nodeEntity.setSequenceNum(pathNode.getSequence());
                nodes.add(nodeEntity);
                
                // 保存节点在列表中的索引（用于创建边）
                nodeIdMap.put(pathNode.getNodeKey(), nodes.size() - 1);
            }
            
            return nodes;
        }
        
        /**
         * 转换为边实体列表（需要先保存节点获取ID，这里使用临时映射）
         * 注意：path 是从受影响接口到改动接口的顺序，但实际的调用关系应该反过来
         * 实际的调用链：改动的接口 → 中间节点 → 受影响的接口
         */
        public List<EdgeRelation> getEdgeRelations(List<PathNode> path) {
            List<EdgeRelation> edges = new ArrayList<>();
            
            // path的顺序是从受影响接口到改动接口，但实际的调用关系应该反过来
            // 所以边的方向应该是：path[i+1] 调用 path[i]（从改动接口到受影响接口）
            for (int i = 0; i < path.size() - 1; i++) {
                EdgeRelation edge = new EdgeRelation();
                // from是调用方（sequenceNum大的，改动的接口方向），to是被调用方（sequenceNum小的，受影响接口方向）
                // 因为path是从受影响接口到改动接口，所以反向：path[i+1]调用path[i]
                edge.setFromNodeKey(path.get(i + 1).getNodeKey());
                edge.setToNodeKey(path.get(i).getNodeKey());
                edges.add(edge);
            }
            
            return edges;
        }
        
        public AnalysisChainLink getLink() {
            return link;
        }
        
        public void setLink(AnalysisChainLink link) {
            this.link = link;
        }
        
        public List<PathNode> getPath() {
            return path;
        }
        
        public void setPath(List<PathNode> path) {
            this.path = path;
        }
    }
    
    /**
     * 路径节点
     */
    public static class PathNode {
        private String className;
        private String methodName;
        private int nodeType;
        private int sequence;
        private String nodeKey;
        
        public String getClassName() {
            return className;
        }
        
        public void setClassName(String className) {
            this.className = className;
        }
        
        public String getMethodName() {
            return methodName;
        }
        
        public void setMethodName(String methodName) {
            this.methodName = methodName;
        }
        
        public int getNodeType() {
            return nodeType;
        }
        
        public void setNodeType(int nodeType) {
            this.nodeType = nodeType;
        }
        
        public int getSequence() {
            return sequence;
        }
        
        public void setSequence(int sequence) {
            this.sequence = sequence;
        }
        
        public String getNodeKey() {
            return nodeKey;
        }
        
        public void setNodeKey(String nodeKey) {
            this.nodeKey = nodeKey;
        }
    }
    
    /**
     * 边关系（临时结构，用于创建数据库边）
     */
    public static class EdgeRelation {
        private String fromNodeKey;
        private String toNodeKey;
        
        public String getFromNodeKey() {
            return fromNodeKey;
        }
        
        public void setFromNodeKey(String fromNodeKey) {
            this.fromNodeKey = fromNodeKey;
        }
        
        public String getToNodeKey() {
            return toNodeKey;
        }
        
        public void setToNodeKey(String toNodeKey) {
            this.toNodeKey = toNodeKey;
        }
    }
}

