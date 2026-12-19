// M8AX Benchmark Cifras: todos los nucleos, busqueda con poda como en mi firmware.
#include <jni.h>
#include <atomic>
#include <thread>
#include <mutex>
#include <condition_variable>
#include <vector>
#include <string>
#include <cstring>
#include <cstdlib>
#include <cstdint>
#include <chrono>
#include <algorithm>
#include <array>
#include <memory>
#include <unistd.h>

struct Paso { int64_t a; char op; int64_t b; int64_t r; int ia; int ib; };
struct Sol {
    int64_t nums[6]{}; int64_t target=0; int64_t valor=0; bool exacto=false;
    Paso pasos[5]{}; int nPasos=0;
};
static std::atomic<bool> g_run{false}, g_pausa{false}, g_auto{true};
static std::atomic<uint64_t> g_total{0}, g_exactas{0}, g_nodos{0}, g_chars{0};
static std::atomic<int> g_hilos{0};
static std::atomic<int> g_hilosDeseados{0}; // 0 = todos los nucleos
static std::atomic<int> g_cifras{2}; // digitos elegidos, se quedan
static std::atomic<bool> g_manualCorriendo{false};
static int64_t g_ultimoManual[6]{}; static int64_t g_ultimoObjetivo=0;
static int hilosPedidos(){
    int max=(int)std::thread::hardware_concurrency(); if(max<1) max=4;
    int n=g_hilosDeseados.load(); if(n<1) n=max;
    return std::max(1,std::min(max,n));
}
static std::mutex g_mu; static Sol g_sol; static std::string g_estado="Parado";
static std::chrono::steady_clock::time_point g_t0;
static std::atomic<double> g_ultimoMs{0};
static std::vector<std::thread> g_workers;
static std::atomic<int> g_vivos{0}; // trabajadores automaticos vivos
static std::mutex g_pausaMu; static std::condition_variable g_pausaCv;

static inline void esperaPausa(){
    if(!g_pausa) return;
    std::unique_lock<std::mutex> lk(g_pausaMu);
    g_pausaCv.wait(lk,[]{ return !g_run || !g_pausa; });
}

struct Ctx {
    int64_t target; int64_t bestVal; int64_t bestDiff; int bestCount=0;
    Paso best[5]{}; Paso cur[5]{}; uint64_t nodes=0; bool done=false;
    std::atomic<int64_t>* sharedDiff=nullptr; // manual: mejor diferencia global
    // El mismo conjunto de numeros se alcanza por muchos caminos en todos
    // los tamanos: si ya lo explore, su subarbol da lo mismo y no lo repito.
    // Huella de 96 bits del conjunto, tabla por hilo reutilizada por generacion.
    struct Slot{ uint64_t h1; uint32_t h2; uint32_t gen; };
    static std::vector<Slot>& tabla(){ static thread_local std::vector<Slot> t; return t; }
    static uint32_t& generacion(){ static thread_local uint32_t g=0; return g; }
    uint32_t miGen=0; int tmask=0;
    void initSeen(){
        auto& t=tabla(); auto& g=generacion();
        if(t.empty()) t.assign(1<<18,Slot{});
        miGen=++g; if(miGen==0){ for(auto& s:t) s.gen=0; miGen=++g; }
        tmask=(1<<18)-1;
    }
    bool yaVisto(const int64_t* vals,int n){
        uint64_t h1=0x1234567ULL+(uint64_t)n, h2=0x7654321ULL^(uint64_t)n;
        for(int i=0;i<n;i++){
            uint64_t x=(uint64_t)vals[i]*0x9E3779B97F4A7C15ULL;
            uint64_t a=x^(x>>29); a*=0xBF58476D1CE4E5B9ULL; a^=a>>31;
            uint64_t b=(x<<17|x>>47)^0x94D049BB133111EBULL;
            b*=0xBF58476D1CE4E5B9ULL; b^=b>>29;
            h1+=a; h2^=b; // suma y xor: el orden de los numeros no importa
        }
        auto& t=tabla(); size_t p=(size_t)h1&(size_t)tmask;
        while(true){
            Slot& s=t[p];
            if(s.gen!=miGen){ s.gen=miGen; s.h1=h1; s.h2=(uint32_t)h2; return false; }
            if(s.h1==h1 && s.h2==(uint32_t)h2) return true;
            p=(p+1)&(size_t)tmask;
        }
    }
    void cand(int64_t v,int steps){
        int64_t d = v>target? v-target : target-v;
        if(d<bestDiff){
            bestDiff=d; bestVal=v; bestCount=steps;
            if(sharedDiff){ int64_t curD=sharedDiff->load(std::memory_order_relaxed);
                while(d<curD && !sharedDiff->compare_exchange_weak(curD,d)){} }
            if(d==0) done=true;
        }
    }
};

template<int N>
static void search(Ctx& c, int64_t* vals, int* ids, int depth){
    if(c.done) return;
    if constexpr(N>=3){ if(c.tmask && c.yaVisto(vals,N)) return; }
    if(c.sharedDiff && c.sharedDiff->load(std::memory_order_relaxed)==0){ c.done=true; return; }
    for(int i=0;i<N-1 && !c.done;i++){
        bool dup=false; for(int k=0;k<i;k++) if(vals[k]==vals[i]){dup=true;break;}
        if(dup) continue;
        for(int j=i+1;j<N && !c.done;j++){
            dup=false; for(int k=i+1;k<j;k++) if(vals[k]==vals[j]){dup=true;break;}
            if(dup) continue;
            int64_t x=vals[i], y=vals[j]; int ix=ids[i], iy=ids[j];
            if(x<y){ std::swap(x,y); std::swap(ix,iy); }
            int64_t rest[6]; int restId[6]; int m=0;
            for(int k=0;k<N;k++) if(k!=i && k!=j){ rest[m]=vals[k]; restId[m]=ids[k]; m++; }
            auto prueba=[&](int64_t r,char op){
                c.nodes++;
                if((c.nodes & 0xFFFFF)==0){ esperaPausa(); if(!g_run){c.done=true;return;}
                    if(c.sharedDiff && c.sharedDiff->load(std::memory_order_relaxed)==0){c.done=true;return;} }
                int64_t d=r>c.target?r-c.target:c.target-r;
                int64_t antes=c.bestDiff;
                if(d<antes){ c.cand(r,depth+1); c.best[depth]={x,op,y,r,ix,iy}; }
                if(c.done) return;
                if constexpr(N>2){ rest[m]=r; restId[m]=depth; search<N-1>(c,rest,restId,depth+1);
                    if(c.bestDiff<antes && c.bestCount>depth) c.best[depth]={x,op,y,r,ix,iy}; }
            };
            if(x+y<=1000000000000LL) prueba(x+y,'+');
            if(!c.done && x!=y) prueba(x-y,'-');
            if(!c.done && x!=1 && y!=1 && y<=1000000){
#if defined(__LP64__)
                __int128 prod=(__int128)x*y;
                if(prod<=1000000000000LL) prueba((int64_t)prod,'x');
#else
                if(x<=1000000 || x<=1000000000000LL/y) prueba(x*y,'x');
#endif
            }
            if(!c.done && y!=1 && (x==y || x>=2*y) && x%y==0) prueba(x/y,'/');
        }
    }
}

static Sol solDe(Ctx& c, const int64_t* nums, int64_t target){
    Sol s; for(int i=0;i<6;i++) s.nums[i]=nums[i]; s.target=target; s.valor=c.bestVal; s.exacto=(c.bestVal==target);
    bool usado[5]={}; if(c.bestCount>0){ usado[c.bestCount-1]=true;
        for(int k=c.bestCount-1;k>=0;k--){ if(!usado[k])continue;
            if(c.best[k].ia>=0) usado[c.best[k].ia]=true;
            if(c.best[k].ib>=0) usado[c.best[k].ib]=true; } }
    s.nPasos=0; for(int k=0;k<c.bestCount;k++) if(usado[k]) s.pasos[s.nPasos++]=c.best[k];
    return s;
}
static Ctx ctxBase(const int64_t* nums,int64_t target){
    Ctx c; c.target=target; c.bestVal=nums[0]; c.bestDiff=llabs(nums[0]-target);
    for(int i=1;i<6;i++){ int64_t d=llabs(nums[i]-target); if(d<c.bestDiff){c.bestDiff=d;c.bestVal=nums[i];} }
    if(c.bestDiff==0) c.done=true; return c;
}

static int digitos(int64_t v){ int d=1; while(v>=10){v/=10;d++;} return d; }
static uint64_t caracteresCuenta(const Sol& s){
    if(s.nPasos==0) return (uint64_t)digitos(s.valor);
    uint64_t n=0; for(int i=0;i<s.nPasos;i++) n+=(uint64_t)(digitos(s.pasos[i].a)+digitos(s.pasos[i].b)+digitos(s.pasos[i].r)+7);
    return n;
}
static uint64_t rng(uint64_t& s){ s^=s<<13; s^=s>>7; s^=s<<17; return s; }

static void workerAuto(int idx){
    g_vivos++;
    uint64_t seed = 0x9E3779B97F4A7C15ULL ^ (uint64_t)(idx+1)*0xBF58476D1CE4E5B9ULL ^
        (uint64_t)std::chrono::steady_clock::now().time_since_epoch().count();
    uint64_t localNodos=0, localTotal=0, localExactas=0, localChars=0;
    while(g_run && g_auto){
        esperaPausa(); if(!g_run||!g_auto) break;
        int dig=g_cifras.load(); int64_t maxNum=1; for(int i=0;i<dig;i++) maxNum*=10; maxNum--;
        int64_t nums[6]; for(int i=0;i<6;i++) nums[i]=1+(rng(seed)%(uint64_t)maxNum); std::sort(nums,nums+6,[](int64_t a,int64_t b){return a>b;});
        int64_t target=1+(rng(seed)%(uint64_t)(maxNum*10+9)); // objetivo: un digito mas
        Ctx c=ctxBase(nums,target);
        c.initSeen(); // compensa en 2, 3, 4 y 5 cifras, medido en todos
        if(!c.done){ int ids[6]={-1,-1,-1,-1,-1,-1}; int64_t v[6]; memcpy(v,nums,sizeof v); search<6>(c,v,ids,0); }
        localNodos+=c.nodes; localTotal++;
        if(c.bestVal==target) localExactas++;
        localChars+=caracteresCuenta(solDe(c,nums,target));
        if(localTotal>=16){ // lotes pequeños: la pantalla no va a trompicones
            g_total.fetch_add(localTotal,std::memory_order_relaxed);
            g_exactas.fetch_add(localExactas,std::memory_order_relaxed);
            g_nodos.fetch_add(localNodos,std::memory_order_relaxed);
            g_chars.fetch_add(localChars,std::memory_order_relaxed);
            localTotal=localExactas=localNodos=localChars=0;
            std::lock_guard<std::mutex> lk(g_mu); g_sol=solDe(c,nums,target);
        }
    }
    g_total.fetch_add(localTotal,std::memory_order_relaxed);
    g_exactas.fetch_add(localExactas,std::memory_order_relaxed);
    g_nodos.fetch_add(localNodos,std::memory_order_relaxed);
    g_chars.fetch_add(localChars,std::memory_order_relaxed);
    g_vivos--;
}

// Manual: tareas de primer nivel repartidas entre todos los hilos.
struct Tarea{ int64_t vals[5]; int ids[5]; Paso primero; };
static Sol g_cacheSol; static bool g_cacheOk=false;
static void solveManual(int64_t nums[6], int64_t target, int nhilos){
    auto t0=std::chrono::steady_clock::now();
    int64_t orden[6]; memcpy(orden,nums,sizeof orden);
    std::sort(orden,orden+6);
    {
        std::lock_guard<std::mutex> lk(g_mu);
        if(g_cacheOk && g_cacheSol.target==target &&
           memcmp(g_cacheSol.nums,orden,sizeof orden)==0){
            g_sol=g_cacheSol; g_ultimoMs=0;
            g_estado="Ya Está Resuelto: Es El Mejor Resultado";
            return;
        }
    }
    std::atomic<int64_t> sharedDiff{INT64_MAX};
    Ctx base=ctxBase(nums,target); sharedDiff=base.bestDiff;
    std::mutex mu; Ctx mejor=base;
    if(!base.done){
        std::vector<Tarea> tareas;
        for(int i=0;i<6;i++) for(int j=i+1;j<6;j++){
            int64_t x=nums[i],y=nums[j]; if(x<y) std::swap(x,y);
            int64_t rest[4]; int m=0; for(int k=0;k<6;k++) if(k!=i&&k!=j) rest[m++]=nums[k];
            for(int o=0;o<4;o++){ int64_t r; char op;
                if(o==0){r=x+y;op='+';} else if(o==1){if(x==y)continue;r=x-y;op='-';}
                else if(o==2){if(x==1||y==1)continue;if(x>1000000000000LL/y)continue;r=x*y;op='x';}
                else {if(y==1||x%y)continue;r=x/y;op='/';}
                Tarea t; t.primero={x,op,y,r,-1,-1};
                for(int k=0;k<4;k++){t.vals[k]=rest[k];t.ids[k]=-1;}
                t.vals[4]=r; t.ids[4]=0; tareas.push_back(t);
            }
        }
        std::atomic<size_t> next{0};
        auto work=[&](){
            while(g_run){
                esperaPausa(); if(!g_run) break;
                size_t ti=next.fetch_add(1); if(ti>=tareas.size()) break;
                if(sharedDiff.load()==0) break;
                Tarea t=tareas[ti];
                Ctx c=ctxBase(nums,target); c.sharedDiff=&sharedDiff;
                c.initSeen();
                int64_t antes=c.bestDiff;
                c.cand(t.vals[4],1);
                if(c.bestDiff<antes) c.best[0]=t.primero;
                if(!c.done){ search<5>(c,t.vals,t.ids,1);
                    if(c.bestDiff<antes && c.bestCount>0) c.best[0]=t.primero; }
                g_nodos.fetch_add(c.nodes,std::memory_order_relaxed);
                std::lock_guard<std::mutex> lk(mu);
                if(c.bestDiff<mejor.bestDiff &&
                   c.bestDiff==llabs(c.bestVal-target)) mejor=c;
            }
        };
        std::vector<std::thread> th;
        for(int i=0;i<nhilos;i++) th.emplace_back(work);
        for(auto& t:th) t.join();
    }
    if(!g_run) return; // cancelado: ni cuenta ni cache, el optimo no esta probado
    double ms=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-t0).count();
    g_ultimoMs=ms; g_total.fetch_add(1); if(mejor.bestVal==target) g_exactas.fetch_add(1);
    Sol sol=solDe(mejor,orden,target);
    g_chars.fetch_add(caracteresCuenta(sol),std::memory_order_relaxed);
    std::lock_guard<std::mutex> lk(g_mu); g_sol=sol; g_cacheSol=sol; g_cacheOk=true;
    g_estado="Manual Listo";
}

static void parar(){ g_run=false; g_pausa=false; g_pausaCv.notify_all();
    for(auto& t:g_workers) if(t.joinable()) t.join(); g_workers.clear(); }

extern "C" {
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_startAuto(JNIEnv*,jclass){
    parar(); g_auto=true; g_run=true; g_t0=std::chrono::steady_clock::now();
    // Automático empieza de cero: contadores, porcentaje, nodos, viaje y tiempo.
    g_total=0; g_exactas=0; g_nodos=0; g_chars=0; g_ultimoMs=0;
    int n=hilosPedidos(); g_hilos=n;
    { std::lock_guard<std::mutex> lk(g_mu); g_estado="Automático"; g_sol=Sol{}; g_cacheOk=false; }
    for(int i=0;i<n;i++) g_workers.emplace_back(workerAuto,i);
}
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_solveManual(JNIEnv* env,jclass,jlongArray arr,jlong target){
    parar(); g_auto=false; g_run=true; g_t0=std::chrono::steady_clock::now();
    int n=hilosPedidos(); g_hilos=n;
    int64_t nums[6]; jlong tmp[6]; env->GetLongArrayRegion(arr,0,6,tmp);
    for(int i=0;i<6;i++){ nums[i]=tmp[i]; g_ultimoManual[i]=nums[i]; }
    g_ultimoObjetivo=target;
    { std::lock_guard<std::mutex> lk(g_mu); g_estado="Buscando…"; }
    auto copia=std::make_shared<std::array<int64_t,6>>(); for(int i=0;i<6;i++)(*copia)[i]=nums[i];
    g_manualCorriendo=true;
    g_workers.emplace_back([copia,target,n](){ solveManual(copia->data(),target,n); g_manualCorriendo=false; });
}
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_pause(JNIEnv*,jclass,jboolean p){
    g_pausa=p; g_pausaCv.notify_all();
    // Seguir tiene que seguir de verdad: si el automatico se quedo sin
    // trabajadores, los relanzo sin resetear contadores ni tiempo.
    if(!p && g_auto && g_vivos.load()==0 && !g_manualCorriendo){
        for(auto& t:g_workers) if(t.joinable()) t.join(); g_workers.clear();
        g_run=true; int n=hilosPedidos(); g_hilos=n;
        { std::lock_guard<std::mutex> lk(g_mu); g_estado="Automático"; }
        for(int i=0;i<n;i++) g_workers.emplace_back(workerAuto,i);
    }
}
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_setThreads(JNIEnv*,jclass,jint n){
    g_hilosDeseados=n;
    int pedidos=hilosPedidos(); g_hilos=pedidos;
    if(!g_run) return;
    bool estabaPausado=g_pausa.load();
    if(g_auto){
        // Reinicio solo de trabajadores: contadores, tiempo y cuenta se quedan.
        parar(); g_auto=true; g_run=true; g_pausa=estabaPausado; g_hilos=pedidos;
        { std::lock_guard<std::mutex> lk(g_mu); g_estado="Automático"; }
        for(int i=0;i<pedidos;i++) g_workers.emplace_back(workerAuto,i);
    } else if(g_manualCorriendo){
        // Manual en marcha: se relanza la misma cuenta con los hilos nuevos.
        int64_t nums[6]; memcpy(nums,g_ultimoManual,sizeof nums);
        int64_t target=g_ultimoObjetivo;
        parar(); g_auto=false; g_run=true; g_pausa=estabaPausado; g_hilos=pedidos;
        { std::lock_guard<std::mutex> lk(g_mu); g_estado="Buscando…"; }
        auto copia=std::make_shared<std::array<int64_t,6>>();
        for(int i=0;i<6;i++)(*copia)[i]=nums[i];
        g_manualCorriendo=true;
        g_workers.emplace_back([copia,target,pedidos](){
            solveManual(copia->data(),target,pedidos); g_manualCorriendo=false; });
    }
}
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_setDigits(JNIEnv*,jclass,jint n){
    if(n<2)n=2; if(n>5)n=5; g_cifras=n;
    if(g_run && g_auto){ // automatico en marcha: pasa a los digitos nuevos
        bool estabaPausado=g_pausa.load(); int pedidos=hilosPedidos();
        parar(); g_auto=true; g_run=true; g_pausa=estabaPausado; g_hilos=pedidos;
        { std::lock_guard<std::mutex> lk(g_mu); g_estado="Automático"; }
        for(int i=0;i<pedidos;i++) g_workers.emplace_back(workerAuto,i);
    }
}
JNIEXPORT void JNICALL Java_com_m8ax_cifras_Native_stop(JNIEnv*,jclass){ parar();
    std::lock_guard<std::mutex> lk(g_mu); g_estado="Parado"; }
JNIEXPORT jstring JNICALL Java_com_m8ax_cifras_Native_state(JNIEnv* env,jclass){
    double seg=std::chrono::duration<double>(std::chrono::steady_clock::now()-g_t0).count();
    uint64_t tot=g_total.load(), ex=g_exactas.load(), nod=g_nodos.load(), chr=g_chars.load();
    Sol s; std::string est; { std::lock_guard<std::mutex> lk(g_mu); s=g_sol; est=g_estado; }
    char buf[4096]; int pos=0;
    pos+=snprintf(buf+pos,sizeof buf-pos,"%s|%d|%llu|%llu|%llu|%.3f|%.3f|%lld|%lld|%d|",
        est.c_str(),g_hilos.load(),(unsigned long long)tot,(unsigned long long)ex,
        (unsigned long long)nod,seg,g_ultimoMs.load(),(long long)s.target,(long long)s.valor,s.exacto?1:0);
    for(int i=0;i<6;i++) pos+=snprintf(buf+pos,sizeof buf-pos,"%lld%s",(long long)s.nums[i],i<5?",":"|");
    pos+=snprintf(buf+pos,sizeof buf-pos,"%llu|",(unsigned long long)chr);
    for(int i=0;i<s.nPasos;i++) pos+=snprintf(buf+pos,sizeof buf-pos,"%lld %c %lld = %lld\n",
        (long long)s.pasos[i].a,s.pasos[i].op,(long long)s.pasos[i].b,(long long)s.pasos[i].r);
    if(s.nPasos==0) pos+=snprintf(buf+pos,sizeof buf-pos,"Sin Pasos: El Número Ya Vale\n");
    return env->NewStringUTF(buf);
}
}
