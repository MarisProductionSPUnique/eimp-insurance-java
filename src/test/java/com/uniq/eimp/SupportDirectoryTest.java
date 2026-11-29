package com.uniq.eimp;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
class SupportDirectoryTest {
 @Test void anonymousDirectoryRedirects() throws Exception {
  var r=new MockHttpServletRequest("GET","/application-dashboard.html");r.setServletPath("/application-dashboard.html");var res=new MockHttpServletResponse();
  new SupportPageFilter().doFilter(r,res,new MockFilterChain());assertEquals(302,res.getStatus());assertEquals("/directory-login.html",res.getRedirectedUrl());
 }
 @Test void ordinarySupportSessionIsNotDirectorySession(){
  var r=new MockHttpServletRequest();r.getSession().setAttribute("supportUser",1L);assertFalse(SupportDirectoryController.authorized(r));
 }
}
