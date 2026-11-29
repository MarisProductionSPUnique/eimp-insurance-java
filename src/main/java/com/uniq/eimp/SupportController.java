package com.uniq.eimp;
import jakarta.servlet.http.*;
import java.time.Instant;
import java.util.Map;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/support")
public class SupportController {
 public record Login(String username,String password,String role){}
 private final ApiMetricsFilter apiMetrics;
 private final AccessLogFilter accessLogs;
 public SupportController(ApiMetricsFilter apiMetrics,AccessLogFilter accessLogs){this.apiMetrics=apiMetrics;this.accessLogs=accessLogs;}
 @GetMapping("/logs") public java.util.List<AccessLogFilter.Entry> logs(HttpServletRequest request,@RequestParam(defaultValue="") String keyword,@RequestParam(defaultValue="") String level,@RequestParam(defaultValue="15") int minutes){authorize(request,"EIMP_SPLUNK");return accessLogs.search(keyword,level,minutes);}
 @GetMapping("/api-metrics") public java.util.List<Map<String,Object>> apiMetrics(HttpServletRequest request){authorize(request,"API_MONITOR");return apiMetrics.snapshot();}
 @PostMapping(value="/login",consumes="application/json")
 public Map<String,String> login(@RequestBody Login input,HttpServletRequest request){
  if(input.role()==null||!SupportHubClient.ROLES.contains(input.role()))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  long id=SupportHubClient.login("EIMP_SUPPORT",input.role(),input.username(),input.password());
  var session=request.getSession(true);request.changeSessionId();
  session.setAttribute("supportExpiry",Instant.now().plusSeconds(1800));
  session.setAttribute("supportUser",id);session.setAttribute("supportUsername",input.username());session.setAttribute("supportRole",input.role());
  return Map.of("username",input.username(),"role",input.role());
 }
 static boolean authorized(HttpServletRequest request,String app){
  var session=request.getSession(false);
  if(session==null||!(session.getAttribute("supportExpiry") instanceof Instant expiry)||!Instant.now().isBefore(expiry)||!(session.getAttribute("supportUser") instanceof Long id)||!(session.getAttribute("supportRole") instanceof String role))return false;
  return SupportHubClient.allowed("EIMP_SUPPORT",role,id)&&(app.equals("EIMP_SUPPORT")||SupportHubClient.allowed(app,role,id));
 }
 private void authorize(HttpServletRequest request,String app){
  if(!authorized(request,app))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
 }
 @GetMapping("/health")
 public Map<String,Object> health(HttpServletRequest request){
  authorize(request,"EIMP_SUPPORT");
  return Map.of("application","EIMP","status","UP","uptimeSeconds",ManagementFactory.getRuntimeMXBean().getUptime()/1000,"database","NOT_CONFIGURED","timestamp",Instant.now().toString(),"username",request.getSession(false).getAttribute("supportUsername"),"role",request.getSession(false).getAttribute("supportRole"));
 }
 @PostMapping(value="/logout",consumes="application/json")
 @ResponseStatus(HttpStatus.NO_CONTENT)
 public void logout(HttpServletRequest request){var session=request.getSession(false);if(session!=null)for(String name:java.util.List.of("supportExpiry","supportUser","supportUsername","supportRole"))session.removeAttribute(name);}

 @GetMapping("/metrics")
 public Map<String,Object> metrics(HttpServletRequest request){
  authorize(request,"EIMP_GRAFANA");
  var result=new java.util.LinkedHashMap<String,Object>();
  var heap=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
  var threads=ManagementFactory.getThreadMXBean();
  result.put("heapUsedBytes",heap.getUsed());result.put("heapMaxBytes",heap.getMax());
  result.put("heapCommittedBytes",heap.getCommitted());
  result.put("threads",threads.getThreadCount());result.put("peakThreads",threads.getPeakThreadCount());
  result.put("processors",Runtime.getRuntime().availableProcessors());
  var os=ManagementFactory.getOperatingSystemMXBean();
  if(os instanceof com.sun.management.OperatingSystemMXBean ext){
   result.put("systemCpuPercent",percent(ext.getCpuLoad()));
   result.put("processCpuPercent",percent(ext.getProcessCpuLoad()));
   result.put("memoryTotalBytes",ext.getTotalMemorySize());
   result.put("memoryFreeBytes",ext.getFreeMemorySize());
  }
  try{var fs=java.nio.file.Files.getFileStore(java.nio.file.Path.of("/"));result.put("diskTotalBytes",fs.getTotalSpace());result.put("diskUsableBytes",fs.getUsableSpace());}catch(java.io.IOException|SecurityException e){result.put("diskTotalBytes",null);result.put("diskUsableBytes",null);}
  result.put("scope","JVM-visible runtime and filesystem; not physical host metrics");
  result.put("timestamp",Instant.now().toString());return result;
 }
 private Double percent(double value){return value<0||!Double.isFinite(value)?null:Math.round(value*10000)/100.0;}
}
