/* Compiles every regex of the app with ICU, the engine behind java.util.regex on Android (the JVM in the unit tests accepts more, e.g. a bare "}"). One pattern per line: "where<TAB>pattern". */
#include <unicode/uregex.h>
#include <unicode/ustring.h>
#include <stdio.h>
#include <string.h>
int main(){ char line[8192]; int n=0,bad=0;
 while(fgets(line,sizeof line,stdin)){ size_t l=strlen(line); if(l&&line[l-1]=='\n') line[--l]=0; if(!l) continue;
  char *tab=strchr(line,'\t'); if(!tab || !tab[1]) continue; *tab=0; const char*pat=tab+1;
  UErrorCode e=U_ZERO_ERROR; UParseError pe; static UChar u[8192]; int32_t ul=0; u_strFromUTF8(u,8192,&ul,pat,-1,&e); URegularExpression*r=U_FAILURE(e)?NULL:uregex_open(u,ul,0,&pe,&e); n++;
  if(U_FAILURE(e)){bad++; printf("FAIL %s: %s  [%s] at %d\n",line,u_errorName(e),pat,pe.offset);} else uregex_close(r);}
 printf("%d patterns, %d failed\n",n,bad); return (bad || n==0)?1:0;}
