package com.analysis.admin.Pojo.Responses;

import com.analysis.admin.Pojo.Entities.AnalysisChainLink;
import lombok.Data;

import java.util.List;

@Data
public class ChainLinkResponse {
    private AnalysisChainLink link;
    private List<ChainNodeResponse> nodes;
    private List<ChainEdgeResponse> edges;
    
    @Data
    public static class ChainNodeResponse {
        private Integer id;
        private String className;
        private String methodName;
        private Integer nodeType;  // 0=中间节点，1=改动的接口，2=受影响的接口
        private Integer sequenceNum;
    }
    
    @Data
    public static class ChainEdgeResponse {
        private Integer fromNodeId;
        private Integer toNodeId;
    }
}



