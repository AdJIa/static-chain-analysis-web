package com.analysis.admin.Pojo.Entities;

import lombok.Data;

import java.util.Date;

@Data
public class AnalysisChainLink {
    private Integer id;
    private Integer taskId;
    private String changedMethod;  // 改动的接口（类名#方法名）
    private String affectedApi;     // 受影响的接口（类名#方法名）
    private String apiType;         // 接口类型：http/dubbo/kafka/grpc
    private String apiUri;          // 接口URI（HTTP的URL或Dubbo的方法名等）
    private Date createTime;
    private Date updateTime;
}



