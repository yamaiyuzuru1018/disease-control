package demo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication @RestController @RequestMapping("/api")
public class DiseaseApplication {
 private static final Map<String,List<String>> FIELDS=Map.of(
  "communities",List.of("name","area","contact","phone"),
  "supplies",List.of("name","category","unit","stock","note"),
  "supply_requests",List.of("supply_id","community_id","applicant","quantity","reason","requested_on"),
  "vaccines",List.of("name","manufacturer","batch_no","stock","expires_on"),
  "vaccinations",List.of("vaccine_id","person","community_id","dose_no","vaccinated_on","note"),
  "health_records",List.of("person","community_id","temperature","symptoms","risk_level","recorded_on"),
  "daily_checkins",List.of("person","community_id","temperature","symptoms","health_status","checked_on"),
  "travel_applications",List.of("person","community_id","destination","departure_on","return_on","reason","status"),
  "risk_reports",List.of("reporter","community_id","location","details","risk_level","reported_on","status"),
  "health_news",List.of("title","category","content","published_on","publisher")
 );
 private final JdbcTemplate db;
 public DiseaseApplication(JdbcTemplate db){this.db=db;}
 public static void main(String[] args){SpringApplication.run(DiseaseApplication.class,args);}
 @GetMapping("/{module}") List<Map<String,Object>> list(@PathVariable String module){fields(module);return db.queryForList("SELECT * FROM "+module+" ORDER BY id DESC");}
 @PostMapping("/{module}") @ResponseStatus(HttpStatus.CREATED) @Transactional
 void create(@PathVariable String module,@RequestBody Map<String,Object> input){
  List<String> cols=fields(module);List<Object> vals=new ArrayList<>();for(String c:cols)vals.add(validate(c,input.get(c)));verifyReferences(cols,vals);
  if(module.equals("travel_applications")&&!((LocalDate)vals.get(4)).isAfter((LocalDate)vals.get(3)))throw error(HttpStatus.BAD_REQUEST,"返程日期必须晚于出发日期");
  if(module.equals("vaccinations"))decrementVaccine(vals.get(0));
  String sql="INSERT INTO "+module+" ("+String.join(",",cols)+") VALUES ("+String.join(",",Collections.nCopies(cols.size(),"?"))+")";db.update(sql,vals.toArray());
 }
 @PutMapping("/{module}/{id}") void edit(@PathVariable String module,@PathVariable long id,@RequestBody Map<String,Object> input){
  List<String> cols=fields(module);List<Object> vals=new ArrayList<>();for(String c:cols)vals.add(validate(c,input.get(c)));verifyReferences(cols,vals);vals.add(id);
  if(module.equals("travel_applications")&&!((LocalDate)vals.get(4)).isAfter((LocalDate)vals.get(3)))throw error(HttpStatus.BAD_REQUEST,"返程日期必须晚于出发日期");
  String set=String.join(",",cols.stream().map(c->c+"=?").toList());if(db.update("UPDATE "+module+" SET "+set+" WHERE id=?",vals.toArray())==0)throw error(HttpStatus.NOT_FOUND,"记录不存在");
 }
 @DeleteMapping("/{module}/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void delete(@PathVariable String module,@PathVariable long id){fields(module);if(db.update("DELETE FROM "+module+" WHERE id=?",id)==0)throw error(HttpStatus.NOT_FOUND,"记录不存在");}
 @PostMapping("/supply_requests/{id}/approve") @Transactional void approve(@PathVariable long id){
  Map<String,Object> row=request(id);if(!"pending".equals(row.get("status")))throw error(HttpStatus.CONFLICT,"申请已经处理");
  int changed=db.update("UPDATE supplies SET stock=stock-? WHERE id=? AND stock>=?",row.get("quantity"),row.get("supply_id"),row.get("quantity"));if(changed==0)throw error(HttpStatus.CONFLICT,"物资库存不足");
  db.update("UPDATE supply_requests SET status='approved' WHERE id=? AND status='pending'",id);
 }
 @PostMapping("/supply_requests/{id}/deny") void deny(@PathVariable long id){if(db.update("UPDATE supply_requests SET status='rejected' WHERE id=? AND status='pending'",id)==0)throw error(HttpStatus.CONFLICT,"申请不存在或已经处理");}
 private Map<String,Object> request(long id){try{return db.queryForMap("SELECT * FROM supply_requests WHERE id=?",id);}catch(Exception e){throw error(HttpStatus.NOT_FOUND,"物资申请不存在");}}
 private void decrementVaccine(Object vaccineId){int changed=db.update("UPDATE vaccines SET stock=stock-1 WHERE id=? AND stock>0 AND expires_on>=?",vaccineId,LocalDate.now());if(changed==0)throw error(HttpStatus.CONFLICT,"疫苗库存不足、已过期或不存在");}
 private void verifyReferences(List<String> cols,List<Object> vals){for(int i=0;i<cols.size();i++)if(cols.get(i).endsWith("_id")){String table=cols.get(i).equals("community_id")?"communities":cols.get(i).equals("supply_id")?"supplies":cols.get(i).equals("vaccine_id")?"vaccines":null;if(table!=null&&db.queryForList("SELECT id FROM "+table+" WHERE id=?",vals.get(i)).isEmpty())throw error(HttpStatus.BAD_REQUEST,"关联记录不存在");}}
 private List<String> fields(String module){List<String> f=FIELDS.get(module);if(f==null)throw error(HttpStatus.NOT_FOUND,"模块不存在");return f;}
 private Object validate(String c,Object v){
  if(c.endsWith("_on"))return date(v);
  if(c.endsWith("_id"))return identifier(v);
  if(List.of("stock","quantity","dose_no").contains(c)){int n=integer(v,0,1000000);if((c.equals("quantity")||c.equals("dose_no"))&&n<1)throw error(HttpStatus.BAD_REQUEST,"数量或剂次须大于零");return n;}
  if(c.equals("temperature")){try{BigDecimal n=new BigDecimal(String.valueOf(v));if(n.compareTo(BigDecimal.ZERO)>=0&&n.compareTo(new BigDecimal("60"))<=0&&n.scale()<=1)return n;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"温度需为有效数字且最多一位小数");}
  int max=switch(c){case "content"->2000;case "details"->1200;case "reason","symptoms","note"->800;case "area","location","destination"->150;case "title"->150;case "name"->120;default->100;};
  if(v instanceof String s&&!s.isBlank()&&s.strip().length()<=max)return s.strip();throw error(HttpStatus.BAD_REQUEST,"必填文本为空或长度超限");
 }
 private long identifier(Object v){try{long id=Long.parseLong(String.valueOf(v));if(id>0)return id;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"请选择有效关联记录");}
 private int integer(Object v,int min,int max){try{int n=Integer.parseInt(String.valueOf(v));if(n>=min&&n<=max)return n;}catch(NumberFormatException ignored){}throw error(HttpStatus.BAD_REQUEST,"请输入有效整数");}
 private LocalDate date(Object v){try{return LocalDate.parse(String.valueOf(v));}catch(DateTimeParseException e){throw error(HttpStatus.BAD_REQUEST,"日期格式无效");}}
 private ResponseStatusException error(HttpStatus s,String m){return new ResponseStatusException(s,m);}
 @ExceptionHandler(ResponseStatusException.class) ResponseEntity<Map<String,String>> problem(ResponseStatusException e){return ResponseEntity.status(e.getStatus()).body(Map.of("error",e.getReason()));}
 @ExceptionHandler(DataIntegrityViolationException.class) @ResponseStatus(HttpStatus.CONFLICT) Map<String,String> conflict(){return Map.of("error","记录重复、关联无效或仍被其他记录引用");}
}
