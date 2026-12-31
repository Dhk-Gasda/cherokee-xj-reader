// Arruma as peças na placa por têmpera simulada. Entrada: grupos com 8 variantes (face, rotação), redes e fixos.
// Uso: arruma entrada.txt saida.txt segundos semente
#include <cstdio>
#include <cstdlib>
#include <cmath>
#include <vector>
#include <random>
#include <chrono>
#include <algorithm>
using namespace std;
struct R{int f;float a,b,c,d;}; struct Pd{int net;float x,y;};
struct Var{vector<R> r;vector<Pd> p;};
struct G{Var v[8];int fixo;float x,y;int k;int faces;float peso;}; // faces: 1 cima, 2 baixo, 3 as duas
int N,M; float W,H; vector<G> g; vector<float> w; vector<vector<pair<int,int>>> netp; vector<vector<int>> gn;
vector<float> nc; 
float netcost(int n){float x0=1e9,x1=-1e9,y0=1e9,y1=-1e9;for(auto&q:netp[n]){auto&b=g[q.first];auto&p=b.v[b.k].p[q.second];float x=b.x+p.x,y=b.y+p.y;x0=min(x0,x);x1=max(x1,x);y0=min(y0,y);y1=max(y1,y);}return w[n]*((x1-x0)+(y1-y0));}
vector<array<float,8>> bb;
void calcbb(int i){auto&b=g[i];array<float,8> z={1e9,1e9,-1e9,-1e9,1e9,1e9,-1e9,-1e9};for(auto&r:b.v[b.k].r){int o=r.f*4;z[o]=min(z[o],b.x+r.a);z[o+1]=min(z[o+1],b.y+r.b);z[o+2]=max(z[o+2],b.x+r.c);z[o+3]=max(z[o+3],b.y+r.d);}bb[i]=z;}
float ov(int i,int j){auto&A=bb[i];auto&B=bb[j];float s=0;bool any=false;for(int f=0;f<2;f++){int o=f*4;if(A[o]<B[o+2]&&B[o]<A[o+2]&&A[o+1]<B[o+3]&&B[o+1]<A[o+3])any=true;}if(!any)return 0;
 auto&a=g[i];auto&b=g[j];for(auto&r:a.v[a.k].r)for(auto&q:b.v[b.k].r)if(r.f==q.f){float dx=min(a.x+r.c,b.x+q.c)-max(a.x+r.a,b.x+q.a),dy=min(a.y+r.d,b.y+q.d)-max(a.y+r.b,b.y+q.b);if(dx>0&&dy>0)s+=dx*dy+0.6f*min(dx,dy);}return s;}
float fora(int i){auto&b=g[i];if(b.fixo)return 0;float s=0;const float m=0.45;for(auto&r:b.v[b.k].r){float dx=max(0.f,m-(b.x+r.a))+max(0.f,b.x+r.c-(W-m)),dy=max(0.f,m-(b.y+r.b))+max(0.f,b.y+r.d-(H-m));s+=(dx+dy)*3+dx*dy;}return s;}
float ovt(int i){float s=fora(i);for(int j=0;j<N;j++)if(j!=i)s+=ov(i,j);return s;}
int main(int c,char**v){FILE*f=fopen(v[1],"r");double T=atof(v[3]);mt19937 rg(atoi(v[4]));
 if(fscanf(f,"%d %d %f %f",&N,&M,&W,&H)!=4)return 1;w.resize(M);for(auto&x:w)if(fscanf(f,"%f",&x)!=1)return 1;g.resize(N);bb.resize(N);netp.resize(M);gn.resize(N);
 for(int i=0;i<N;i++){auto&b=g[i];if(fscanf(f,"%d %f %f %d %d",&b.fixo,&b.x,&b.y,&b.k,&b.faces)!=5)return 1;for(int k=0;k<8;k++){int a,e;if(fscanf(f,"%d %d",&a,&e)!=2)return 1;b.v[k].r.resize(a);b.v[k].p.resize(e);for(auto&r:b.v[k].r)if(fscanf(f,"%d %f %f %f %f",&r.f,&r.a,&r.b,&r.c,&r.d)!=5)return 1;for(auto&p:b.v[k].p)if(fscanf(f,"%d %f %f",&p.net,&p.x,&p.y)!=3)return 1;}
  for(int e=0;e<(int)b.v[0].p.size();e++){int n=b.v[0].p[e].net;if(n>=0){netp[n].push_back({i,e});if(find(gn[i].begin(),gn[i].end(),n)==gn[i].end())gn[i].push_back(n);}}}
 uniform_real_distribution<float> U(0,1);vector<int> mv;for(int i=0;i<N;i++)if(!g[i].fixo){mv.push_back(i);}
 bool warm=c>5; for(int i:mv){auto&b=g[i];if(!warm){b.x=U(rg)*W;b.y=U(rg)*H;do b.k=int(U(rg)*8);while(!(b.faces>>(b.k/4)&1));}}
 for(int i=0;i<N;i++)calcbb(i);nc.resize(M);double C=0;for(int n=0;n<M;n++)C+=nc[n]=netcost(n);double O=0;for(int i=0;i<N;i++){O+=fora(i);for(int j=0;j<i;j++)O+=ov(i,j);}
 auto t0=chrono::steady_clock::now();double t=0;float Th=warm?3:60,Tl=0.15;long it=0,ac=0;vector<float> sv;float lam=1,Tp=Th;
 while(true){if((it++&255)==0){t=chrono::duration<double>(chrono::steady_clock::now()-t0).count()/T;if(t>=1)break;Tp=Th*pow(Tl/Th,t);lam=(warm?20:1)*pow(warm?6:120,min(1.0,t*1.15));}
  int i=mv[int(U(rg)*mv.size())];int j=-1;auto&b=g[i];float ox=b.x,oy=b.y;int ok=b.k;float qx=0,qy=0;int qk=0;float u=U(rg);float rad=max(0.3f,(warm?6:40)*float(pow(1-t,1.5)));
  if(u<0.62){b.x+=(U(rg)*2-1)*rad;b.y+=(U(rg)*2-1)*rad;if(U(rg)<0.3){b.x=round(b.x*4)/4;b.y=round(b.y*4)/4;}}
  else if(u<0.78){b.k=(b.k/4)*4+int(U(rg)*4);}
  else if(u<0.86){if(b.faces!=3)continue;b.k=(b.k+4)%8;}
  else {j=mv[int(U(rg)*mv.size())];if(j==i)continue;auto&q=g[j];qx=q.x;qy=q.y;qk=q.k;b.x=qx;b.y=qy;q.x=ox;q.y=oy;if(b.k/4!=qk/4){if(b.faces==3&&q.faces==3){b.k=(b.k+4)%8;q.k=(q.k+4)%8;}else{b.x=ox;b.y=oy;q.x=qx;q.y=qy;continue;}}}
  if(b.x<0||b.y<0||b.x>W||b.y>H){b.x=ox;b.y=oy;b.k=ok;if(j>=0){g[j].x=qx;g[j].y=qy;g[j].k=qk;}continue;}
  // custo antigo de sobreposição: com a posição antiga
  float nx=b.x,ny=b.y;int nk=b.k;float mx=0,my=0;int mk=0;if(j>=0){mx=g[j].x;my=g[j].y;mk=g[j].k;}
  b.x=ox;b.y=oy;b.k=ok;if(j>=0){g[j].x=qx;g[j].y=qy;g[j].k=qk;}
  float o0=ovt(i)+(j>=0?ovt(j)-ov(i,j):0);
  b.x=nx;b.y=ny;b.k=nk;calcbb(i);if(j>=0){g[j].x=mx;g[j].y=my;g[j].k=mk;calcbb(j);}
  float o1=ovt(i)+(j>=0?ovt(j)-ov(i,j):0);
  float d=0;sv.clear();for(int n:gn[i]){float z=netcost(n);d+=z-nc[n];sv.push_back(z);}if(j>=0)for(int n:gn[j]){if(find(gn[i].begin(),gn[i].end(),n)!=gn[i].end()){sv.push_back(-1);continue;}float z=netcost(n);d+=z-nc[n];sv.push_back(z);}
  double D=d+lam*(o1-o0);
  if(D<=0||U(rg)<exp(-D/Tp)){ac++;C+=d;O+=o1-o0;int s=0;for(int n:gn[i])nc[n]=sv[s++];if(j>=0)for(int n:gn[j]){if(sv[s]>=0)nc[n]=sv[s];s++;}}
  else{b.x=ox;b.y=oy;b.k=ok;calcbb(i);if(j>=0){g[j].x=qx;g[j].y=qy;g[j].k=qk;calcbb(j);}}}
 printf("semente %s: %ld M passos, fios %.0f mm, sobreposicao %.2f\n",v[4],it/1000000,C,O);
 for(int i=0;i<N;i++)for(int j=0;j<i;j++){float o=ov(i,j);if(o>0.02&&c>6)printf("  %d %d %.2f\n",i,j,o);}
 f=fopen(v[2],"w");fprintf(f,"%f %f\n",C,O);for(auto&b:g)fprintf(f,"%f %f %d\n",b.x,b.y,b.k);fclose(f);}
