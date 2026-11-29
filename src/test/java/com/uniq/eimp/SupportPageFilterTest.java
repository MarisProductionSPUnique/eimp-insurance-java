package com.uniq.eimp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class SupportPageFilterTest {
 @Test void anonymousSupportPagesRedirect() throws Exception{
  for(String path:SupportPageFilter.PAGES.keySet()){
   var req=new MockHttpServletRequest("GET",path);req.setServletPath(path);var res=new MockHttpServletResponse();
   new SupportPageFilter().doFilter(req,res,new MockFilterChain());
   assertEquals(302,res.getStatus());assertEquals("/support.html",res.getRedirectedUrl());
  }
 }
 @Test void customerAndSupportLoginRemainReachable() throws Exception{
  for(String path:java.util.List.of("/","/employee.html","/support.html")){
   var req=new MockHttpServletRequest("GET",path);req.setServletPath(path);var chain=new MockFilterChain();
   new SupportPageFilter().doFilter(req,new MockHttpServletResponse(),chain);assertSame(req,chain.getRequest());
  }
 }
 @Test void anonymousJavaSimulationDenied(){
  assertThrows(org.springframework.web.server.ResponseStatusException.class,()->new ExceptionSimulatorController().simulate("sql",new MockHttpServletRequest()));
 }
}
