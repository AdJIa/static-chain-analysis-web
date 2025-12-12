package com.analysis.admin.Pojo.Entities;

import lombok.Data;

import java.util.Date;

@Data
public class AnalysisChainNodeEntity {
    private Integer id;
    private Integer linkId;
    private String className;
    private String methodName;
    private Integer nodeType;  // 0=中间节点，1=改动的接口，2=受影响的接口
    private Integer sequenceNum;  // 在链路中的顺序
    private Date createTime;
}



