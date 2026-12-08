import pino from "pino";
import { ENV } from "../config/env.js";

export const logger = pino({
  redact: ['req.headers.authorization', 'req.headers.cookie', 'res.headers.set-cookie'],
  level: ENV.NODE_ENV === "production" ? "info" : "debug",
  transport: ENV.NODE_ENV !== "production" ? { target: "pino-pretty" } : undefined,
});
