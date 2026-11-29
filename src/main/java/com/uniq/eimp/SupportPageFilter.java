package com.uniq.eimp;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
@Component
public class SupportPageFilter extends OncePerRequestFilter {
 static final Map<String,String> PAGES=Map.of("/logs.html","EIMP_SPLUNK","/simulator.html","EIMP_SUPPORT","/alerts.html","EIMP_GRAFANA","/batches.html","AUTOSYS","/business.html","EIMP_SUPPORT");
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException{
  if("/application-dashboard.html".equals(req.getServletPath())){
   res.setHeader("Cache-Control","no-store");
   try{if(!SupportDirectoryController.authorized(req)){res.sendRedirect("/directory-login.html");return;}}
   catch(ResponseStatusException e){res.sendError(e.getStatusCode().value(),"Support authorization unavailable");return;}
   chain.doFilter(req,res);return;
  }
  String app=PAGES.get(req.getServletPath());
  if(app==null){chain.doFilter(req,res);return;}
  res.setHeader("Cache-Control","no-store");
  try{
   if(!SupportController.authorized(req,"EIMP_SUPPORT")){res.sendRedirect("/support.html");return;}
   if(!app.equals("EIMP_SUPPORT")&&!SupportController.authorized(req,app)){res.sendError(403,"Approved application access required");return;}
  }catch(ResponseStatusException e){res.sendError(e.getStatusCode().value(),"Support authorization unavailable");return;}
  chain.doFilter(req,res);
 }
}
